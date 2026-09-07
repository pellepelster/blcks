package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.defaultLockConfig
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.references.NamedResourceEntityReference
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

    /** What the locked run handed back to be done once the lock is gone; see [afterUnlock]. */
    private val afterUnlock = mutableListOf<() -> Unit>()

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

    private val jobsConfiguration = applicationContext.getBean(SolidblocksJobsConfiguration::class.java)

    val jobManager = applicationContext.getBean(JobManager::class.java)

    override fun execute(context: JobExecutionContext) {
        if (interrupted) {
            return
        }

        val id = entityId(UUID.fromString(context.jobDetail.jobDataMap.getString(JOB_DATA_ENTITY_ID_KEY)))

        val entity = repository.get(id, adminPermissions())
        if (entity == null) {
            // The entity is gone for good - a row is never brought back - so the job would only
            // repeat this on every fire until the next restart. Removing itself is what keeps a
            // deletion that missed a job (or a job whose group nobody could derive from the id)
            // from turning into a permanent error in the log.
            logger.warn {
                "entity with id '${id.uuid}' not found in repository '${repository::class.java.simpleName}', removing its job"
            }
            context.scheduler.deleteJob(context.jobDetail.key)
            return
        }

        if (isRetired(entity)) {
            // Same as a row that is gone: the entity is still there, but this job is no longer
            // what reconciles it. A stop that missed a job - a drain that timed out, a restart
            // between the flag and the stop - would otherwise fire it against the entity until
            // the next restart. Removing itself is the backstop that stop cannot give.
            logger.info { "${entity.logText()} is retired for ${javaClass.simpleName}, removing its job" }
            context.scheduler.deleteJob(context.jobDetail.key)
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

            if (!parentHealthAllowsRun(entity, reference)) {
                return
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
                defaultLockConfig(lockName(entity), jobsConfiguration.lockDuration),
            )

        if (!result.wasExecuted()) {
            logger.info { "skipped execution for ${entity.logText()} because it was locked" }
        }

        // Only after the lock is gone: a follow-up job shares this entity's lock name, and quartz
        // fires it as soon as it is scheduled, so scheduling one from inside the locked run hands
        // it a lock it cannot take. It is then skipped, and the next round repeats it - on a busy
        // controller the follow-up never runs at all.
        val deferred = afterUnlock.toList()
        afterUnlock.clear()
        deferred.forEach { it() }
    }

    /**
     * Runs [action] once this run's lock is released. A job instance serves a single fire, so this
     * needs no synchronization.
     */
    protected fun afterUnlock(action: () -> Unit) {
        afterUnlock.add(action)
    }

    /**
     * Drops what [afterUnlock] collected, for a run whose result is thrown away - the follow-up
     * work was handed over on behalf of a result that is not going to be recorded.
     */
    protected fun dropAfterUnlock() {
        afterUnlock.clear()
    }

    /**
     * Whether the parent's health lets this run start. A job that changes the entity needs a parent
     * that is healthy right now; [BaseHealthCheckJob] relaxes this to "was healthy at least once".
     * Logs its own reason, so a skipped run says what it looked at.
     */
    open fun parentHealthAllowsRun(
        entity: T,
        parent: NamedResourceEntityReference<*, *, *>,
    ): Boolean {
        val health = entityHealthService.latest(parent.id)?.status
        if (health == HealthStatus.healthy) {
            logger.debug { "parent ${parent.logText()} of ${entity.logText()} is '$health'" }
            return true
        }

        logger.info { "parent ${parent.logText()} of ${entity.logText()} is not healthy ($health), skipping job" }
        return false
    }

    /**
     * Whether [entity] has moved on from what this job does - a deployment whose delete was asked
     * for is retired for its diff and apply, a deployment whose delete is complete for its
     * destroy. A job that fires on a retired entity removes itself from the scheduler before it
     * takes a lock or reads a status; see [execute]. The default retires nothing.
     */
    open fun isRetired(entity: T): Boolean = false

    /**
     * What this run excludes other runs from. The entity by default; a job that works on a machine
     * names the machine instead, so everything touching one machine takes the same lock - see
     * [de.solidblocks.cloud.backend.deployment.DeploymentApplyJob].
     */
    open fun lockName(entity: T) = entity.id.toString()

    abstract fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean

    /** The entity this job's parent gate reads, paired with its status enum; null when there is none. */
    abstract fun parentEntity(entity: T): ParentStatusReference<*>?

    abstract fun entityId(uuid: UUID): ID
}
