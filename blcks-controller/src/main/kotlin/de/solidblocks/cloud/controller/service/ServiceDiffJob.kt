package de.solidblocks.cloud.controller.service

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.controller.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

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
        currentStatus: ServiceStatus?,
        jobData: JobDataMap,
    ) = ServiceStatus.idle

    override fun parentEntity(entity: ServiceEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServiceId(uuid)
}
