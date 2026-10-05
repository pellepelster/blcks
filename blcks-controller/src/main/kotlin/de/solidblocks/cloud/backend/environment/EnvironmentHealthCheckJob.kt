package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.SolidblocksEnvironmentsConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.controller.provisioner.ProvisionerFactory
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class EnvironmentHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    val service: EnvironmentService,
    jobConfiguration: SolidblocksEnvironmentsConfiguration,
) : BaseHealthCheckJob<EnvironmentEntity, EnvironmentId>(
        applicationContext,
        repository,
        EnvironmentHealthCheckJob::class,
        jobConfiguration,
    ) {
    override fun healthCheck(
        entity: EnvironmentEntity,
        jobData: JobDataMap,
    ): HealthStatus {
        val bucket = service.provisionedBackupBucket(entity) ?: return HealthStatus.healthy

        val credentials = applicationContext.getBean(ProviderCredentialsService::class.java).forEnvironment(entity.id)

        return applicationContext.getBean(ProvisionerFactory::class.java).provisioner(credentials).use { provisioner ->
            val runtime =
                try {
                    provisioner.lookup(bucket)
                } catch (e: Exception) {
                    logger.warn(e) { "looking up ${bucket.logText()} of ${entity.logText()} failed" }
                    null
                }

            if (runtime != null) {
                HealthStatus.healthy
            } else {
                logger.info { "${entity.logText()} has no ${bucket.logText()}" }

                if (entityHealthService.latest(entity)?.status == HealthStatus.unknown) {
                    HealthStatus.unhealthy
                } else {
                    HealthStatus.unknown
                }
            }
        }
    }

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*> = entity.tenant.asStatusParent()

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)
}
