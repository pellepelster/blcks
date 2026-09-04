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

/**
 * Health check for environments: an environment is healthy while the bucket it backs up to is in
 * the account.
 *
 * The environment has no endpoint of its own to probe - its servers are checked individually -
 * but it does own one thing that can go missing behind the controller's back: the bucket its own
 * apply made. A service type that always backs up cannot run without it, so an environment that
 * lost it is not a working environment, and the entities under it wait for their parent's first
 * healthy result before they check themselves (see [BaseHealthCheckJob]).
 *
 * An installation with no AWS account registered provisions no bucket for any environment, so
 * there is nothing to miss and the environment is healthy. See [EnvironmentDiffJob] for the same
 * reasoning on status. An environment that has not been provisioned with its bucket yet is healthy
 * for the same reason - see [EnvironmentService.provisionedBackupBucket], which is what separates
 * that from the loss this check reports.
 */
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
            // an account that cannot answer is not an account that answered "gone", but the
            // instances in the environment cannot write their backups either way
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
                HealthStatus.unhealthy
            }
        }
    }

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*> = entity.tenant.asStatusParent()

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)
}
