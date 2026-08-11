package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.EntityStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Status job for services, reporting [EntityStatus.ok] unconditionally.
 *
 * A service owns no provisioned infrastructure of its own — its deployments do — so
 * there is nothing to diff yet. Without a status job at all it would stay `unknown`
 * forever, which reads as "broken" in the console; this reports the service itself as
 * healthy until there is something real to reconcile. Replace [entityStatus] with an
 * actual diff once services gain reconcilable state.
 *
 * Runs on every status so it also recovers an entity from `error`.
 */
@Component
class ServiceDiffJob(
    applicationContext: ApplicationContext,
    repository: ServicesRepository,
) : BaseEntityStatusJob<ServiceEntity, ServiceId>(
        applicationContext,
        repository,
        ServiceDiffJob::class,
        EntityStatus.entries.toSet(),
    ) {
    override fun entityStatus(
        entity: ServiceEntity,
        jobData: JobDataMap,
    ) = EntityStatus.ok

    override fun parentEntity(entity: ServiceEntity) = null

    override fun entityId(uuid: UUID) = ServiceId(uuid)
}
