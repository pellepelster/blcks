package de.solidblocks.cloud.backend.jobs

import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

/**
 * A job that records a status for the entity it runs on. The status enum [S] is bound to the entity
 * by [HasEntityStatus], so a job cannot report a value the entity's reader would fail to parse.
 */
abstract class BaseEntityStatusJob<T, ID, S>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    /** Recorded when [entityStatus] throws; also names the enum the other defaults are taken from. */
    protected val errorStatus: S,
    /** The statuses this job runs for. An entity with no status row yet always runs. */
    private val runOnStatuses: Set<S> = errorStatus.declaringJavaClass.enumConstants.toSet(),
    backoff: Boolean = false,
) : BaseEntityJob<T, ID>(applicationContext, repository, loggerName, backoff)
    where T : Entity<ID>, T : HasEntityStatus<S>, ID : EntityId, S : Enum<S>, S : EntityStatusValue {
    protected val entityStatusService = applicationContext.getBean(EntityStatusService::class.java)

    // Fails the Spring context rather than the first fire, which used to pass silently until then.
    init {
        require(runOnStatuses.isNotEmpty()) { "'runOnStatuses' is empty, job will never run" }
    }

    override fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean {
        val current = entityStatusService.latest(entity)?.status
        if (current != null && current !in runOnStatuses) {
            return true
        }

        val status =
            try {
                entityStatus(entity, jobData)
            } catch (e: Exception) {
                logger.error(e) { "failed to execute job for ${entity.logText()}" }
                errorStatus
            }

        if (current != status) {
            onStatusChange(entity, current, status, jobData)
        }

        entityStatusService.updateStatus(entity, status)

        return !status.isError
    }

    abstract fun entityStatus(
        entity: T,
        jobData: JobDataMap,
    ): S

    /** [oldStatus] is null when the entity had no status row yet. */
    open fun onStatusChange(
        entity: T,
        oldStatus: S?,
        newStatus: S,
        jobData: JobDataMap,
    ) {
    }
}
