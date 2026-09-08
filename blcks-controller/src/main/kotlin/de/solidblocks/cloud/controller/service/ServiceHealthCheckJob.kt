package de.solidblocks.cloud.controller.service

import de.solidblocks.base.SolidblocksServicesConfiguration
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class ServiceHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: ServicesRepository,
    jobConfiguration: SolidblocksServicesConfiguration,
) : BaseHealthCheckJob<ServiceEntity, ServiceId>(
        applicationContext,
        repository,
        ServiceHealthCheckJob::class,
        jobConfiguration,
    ) {
    override fun healthCheck(
        entity: ServiceEntity,
        jobData: JobDataMap,
    ): HealthStatus = HealthStatus.healthy

    override fun parentEntity(entity: ServiceEntity): ParentStatusReference<*> = entity.resourceGroup.tenant.asStatusParent()

    override fun entityId(uuid: UUID) = ServiceId(uuid)
}
