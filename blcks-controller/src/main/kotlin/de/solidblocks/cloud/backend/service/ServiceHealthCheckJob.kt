package de.solidblocks.cloud.backend.service

import de.solidblocks.base.SolidblocksServicesConfiguration
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Health check for services, reporting healthy unconditionally - a service has no endpoint of
 * its own to probe; its deployments do. It exists so the console shows a health, rather than the
 * `unknown` an entity without any health row keeps forever. See [ServiceDiffJob] for the same
 * reasoning on status.
 */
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

    override fun parentEntity(entity: ServiceEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServiceId(uuid)
}
