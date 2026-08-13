package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class ServiceHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: ServicesRepository,
) : BaseHealthCheckJob<ServiceEntity, ServiceId>(
        applicationContext,
        repository,
        ServiceHealthCheckJob::class,
    ) {
    override fun healthCheck(
        entity: ServiceEntity,
        jobData: JobDataMap,
    ): HealthStatus = HealthStatus.healthy

    override fun parentEntity(entity: ServiceEntity): ParentStatusReference<*>? = null

    override fun onHealthy(entity: ServiceEntity) {
        logger.info { "${entity.logText()} changed to healthy" }
    }

    override fun entityId(uuid: UUID) = ServiceId(uuid)
}
