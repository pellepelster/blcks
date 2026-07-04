package de.solidblocks.cloud.backend.jobs

import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatus.unknown
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

abstract class BaseEntityStatusJob<T : Entity<ID>, ID : EntityId>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    private val runOnStatuses: Set<EntityStatus>,
    backoff: Boolean = false,
) : BaseEntityJob<T, ID>(applicationContext, repository, loggerName, backoff) {
    protected val entityStatusService = applicationContext.getBean(EntityStatusService::class.java)

    override fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean {
        if (runOnStatuses.isEmpty()) {
            throw RuntimeException("'runOnStatuses' is empty, job will never run")
        }

        val currentStatusWithDefault = entityStatusService.latest(entity)?.status ?: unknown
        if (runOnStatuses.contains(currentStatusWithDefault)) {
            val status =
                try {
                    entityStatus(entity, jobData)
                } catch (e: Exception) {
                    logger.error(e) { "failed to execute job for ${entity.logText()}" }
                    EntityStatus.error
                }

            updateEntityStatus(entity, status, jobData)

            return status == EntityStatus.ok || status == EntityStatus.applyPending
        }

        return true
    }

    abstract fun entityStatus(
        entity: T,
        jobData: JobDataMap,
    ): EntityStatus

    private fun updateEntityStatus(
        entity: T,
        newStatus: EntityStatus,
        jobData: JobDataMap,
    ) {
        val oldStatus = entityStatusService.latest(entity)?.status ?: unknown

        if (oldStatus != newStatus) {
            onStatusChange(entity, oldStatus, newStatus, jobData)
        }

        entityStatusService.updateStatus(entity, newStatus)
    }

    open fun onStatusChange(
        entity: T,
        oldStatus: EntityStatus,
        newStatus: EntityStatus,
        jobData: JobDataMap,
    ) {
    }
}
