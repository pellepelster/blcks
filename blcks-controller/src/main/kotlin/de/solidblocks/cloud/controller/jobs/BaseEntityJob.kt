package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.logText
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.defaultLockConfig
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.ParentStatusReference
import io.github.oshai.kotlinlogging.KotlinLogging
import net.javacrumbs.shedlock.core.LockingTaskExecutor
import org.quartz.InterruptableJob
import org.quartz.Job
import org.quartz.JobDataMap
import org.quartz.JobExecutionContext
import org.springframework.context.ApplicationContext
import java.util.UUID
import kotlin.reflect.KClass

abstract class BaseEntityJob<T : Entity<ID>, ID : EntityId>(
    val applicationContext: ApplicationContext,
    val repository: Repository<T, ID>,
    loggerName: KClass<*>,
) : Job,
    InterruptableJob {
    val logger = KotlinLogging.logger(loggerName.qualifiedName.toString())

    /**
     * Set from the scheduler thread while the job runs on a worker thread, hence volatile. The
     * job factory builds a fresh instance per fire, so the flag is scoped to this one run.
     */
    @Volatile
    private var interrupted = false

    /** Whether the scheduler asked this run to stop; see [checkInterrupted] for the throwing form. */
    protected val isInterrupted: Boolean get() = interrupted

    /**
     * Quartz only delivers this to jobs implementing [InterruptableJob], and only sets a flag -
     * stopping is cooperative, so long-running work has to call [checkInterrupted] at points
     * where abandoning the run leaves the entity in a state the next run can pick up from.
     */
    override fun interrupt() {
        logger.info { "interrupt requested for ${javaClass.simpleName}" }
        interrupted = true
    }

    /** Abandons the run via [JobInterruptedException] once the scheduler asked it to stop. */
    protected fun checkInterrupted(step: String) {
        if (interrupted) {
            throw JobInterruptedException("job ${javaClass.simpleName} interrupted before '$step'")
        }
    }

    private val entityStatusService = applicationContext.getBean(EntityStatusService::class.java)

    private val entityHealthService = applicationContext.getBean(EntityHealthService::class.java)

    private val executor = applicationContext.getBean(LockingTaskExecutor::class.java)

    val jobManager = applicationContext.getBean(JobManager::class.java)

    override fun execute(context: JobExecutionContext) {
        if (interrupted) {
            return
        }

        val id = entityId(UUID.fromString(context.jobDetail.jobDataMap.getString(JOB_DATA_ENTITY_ID_KEY)))

        val entity = repository.get(id, adminPermissions())
        if (entity == null) {
            logger.error { "entity with id '${id.uuid}' not found in repository '${repository::class.java.simpleName}'" }
            return
        }

        logger.info { "starting job for ${entity.logText()}" }

        val parent = parentEntity(entity)

        if (parent != null) {
            val reference = parent.reference
            // The parent's status enum is only known at runtime, so the reference carries it and
            // resolves the stored name itself; the gate only needs the tone.
            val status = entityStatusService.latestRaw(reference.id)?.status?.let { parent.statusOf(it) }

            when {
                status == null -> {
                    logger.info { "parent ${reference.logText()} of ${entity.logText()} has no status, skipping job" }
                    return
                }

                status.isError -> {
                    logger.error { "parent ${reference.logText()} of ${entity.logText()} has status '$status' skipping job" }
                    return
                }

                status.isReady -> {
                    logger.debug { "parent ${reference.logText()} of ${entity.logText()} has status '$status'" }
                }

                else -> {
                    logger.info { "parent ${reference.logText()} of ${entity.logText()} has status '$status' skipping job" }
                    return
                }
            }

            when (val health = entityHealthService.latest(reference.id)?.status) {
                HealthStatus.healthy -> {
                    logger.debug { "parent ${reference.logText()} of ${entity.logText()} is '$health'" }
                }

                else -> {
                    logger.info { "parent ${reference.logText()} of ${entity.logText()} is not healthy ($health), skipping job" }
                    return
                }
            }
        }

        val result =
            executor.executeWithLock(
                LockingTaskExecutor.TaskWithResult {
                    try {
                        checkInterrupted("execute")
                        if (executeForEntity(entity, context.mergedJobDataMap)) {
                            logger.debug { "entity job finished for ${entity.logText()}" }
                            true
                        } else {
                            logger.error { "entity job failed for ${entity.logText()}" }
                            false
                        }
                    } catch (e: JobInterruptedException) {
                        // Not a failure: the entity was retired mid-run, so the run is abandoned
                        // without a status of its own.
                        logger.info { "entity job interrupted for ${entity.logText()}: ${e.message}" }
                        true
                    } catch (e: Exception) {
                        logger.error(e) { "entity job failed with exception for ${entity.logText()}" }
                        false
                    }
                },
                defaultLockConfig(lockName(entity)),
            )

        if (!result.wasExecuted()) {
            logger.info { "skipped execution for ${entity.logText()} because it was locked" }
        }
    }

    open fun lockName(entity: T) = entity.id.toString()

    abstract fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean

    /** The entity this job's parent gate reads, paired with its status enum; null when there is none. */
    abstract fun parentEntity(entity: T): ParentStatusReference<*>?

    abstract fun entityId(uuid: UUID): ID
}
