package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Status job for services, reporting [ServiceStatus.ok] unconditionally.
 *
 * A service owns no provisioned infrastructure of its own - its deployments do - so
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
) : BaseEntityStatusJob<ServiceEntity, ServiceId, ServiceStatus>(
        applicationContext,
        repository,
        ServiceDiffJob::class,
        ServiceStatus.error,
    ) {
    override fun entityStatus(
        entity: ServiceEntity,
        jobData: JobDataMap,
    ) = ServiceStatus.ok

    override fun parentEntity(entity: ServiceEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServiceId(uuid)
}
