package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.entities.DeletableEntity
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
import de.solidblocks.cloud.model.status.EntityStatusValue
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

    @Volatile
    private var interrupted = false

    protected val isInterrupted: Boolean get() = interrupted

    private val afterUnlock = mutableListOf<() -> Unit>()

    override fun interrupt() {
        logger.info { "interrupt requested for ${javaClass.simpleName}" }
        interrupted = true
    }

    protected fun checkInterrupted(step: String) {
        if (interrupted) {
            throw JobInterruptedException("job ${javaClass.simpleName} interrupted before '$step'")
        }
    }

    protected val entityStatusService = applicationContext.getBean(EntityStatusService::class.java)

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
            logger.warn {
                "entity with id '${id.uuid}' not found in repository '${repository::class.java.simpleName}', removing its job"
            }
            context.scheduler.deleteJob(context.jobDetail.key)
            return
        }

        if (isDone(entity)) {
            logger.info { "${javaClass.simpleName} is done with ${entity.logText()}, removing its job" }
            context.scheduler.deleteJob(context.jobDetail.key)
            return
        }

        skipReason(entity)?.let { reason ->
            logger.info { "skipping this fire for ${entity.logText()}: $reason" }
            return
        }

        logger.info { "starting job for ${entity.logText()}" }

        val parent = parentEntity(entity)

        if (parent != null) {
            val reference = parent.reference
            val status = entityStatusService.latestRaw(reference.id)?.status?.let { parent.statusOf(it) }

            if (parentStatusSkipsRun(status, reference, entity)) return

            if (!parentHealthAllowsRun(entity, reference)) {
                onParentNotReady(entity, "waits for ${reference.logText()} to become healthy")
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

        val deferred = afterUnlock.toList()
        afterUnlock.clear()
        deferred.forEach { it() }
    }

    open fun onParentNotReady(
        entity: T,
        reason: String,
    ) {
    }

    protected fun afterUnlock(action: () -> Unit) {
        afterUnlock.add(action)
    }

    protected fun dropAfterUnlock() {
        afterUnlock.clear()
    }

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

    open fun isDone(entity: T): Boolean = entity is DeletableEntity && entity.deletionRequested != null

    open fun skipReason(entity: T): String? = null

    open fun lockName(entity: T) = entity.id.toString()

    abstract fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean

    abstract fun parentEntity(entity: T): ParentStatusReference<*>?

    abstract fun entityId(uuid: UUID): ID

    private fun parentStatusSkipsRun(
        status: EntityStatusValue?,
        reference: NamedResourceEntityReference<*, *, *>,
        entity: T,
    ): Boolean {
        when {
            status == null -> {
                logger.info { "parent ${reference.logText()} of ${entity.logText()} has no status, skipping job" }
                onParentNotReady(entity, "waits for ${reference.logText()}, which has no provisioner status yet")
                return true
            }

            status.isError -> {
                logger.error { "parent ${reference.logText()} of ${entity.logText()} has status '$status' skipping job" }
                onParentNotReady(entity, "waits for ${reference.logText()}, whose provisioner status is '$status'")
                return true
            }

            status.isReady -> {
                logger.debug { "parent ${reference.logText()} of ${entity.logText()} has status '$status'" }
            }

            else -> {
                logger.info { "parent ${reference.logText()} of ${entity.logText()} has status '$status' skipping job" }
                onParentNotReady(entity, "waits for ${reference.logText()}, whose provisioner status is '$status'")
                return true
            }
        }
        return false
    }
}
