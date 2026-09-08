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
 * An environment is healthy while the bucket it backs up to is in the account.
 *
 * The environment has no endpoint to probe - its servers are checked individually - but the bucket
 * its own apply made can go missing behind the controller's back. A service type that always backs
 * up cannot run without it, and the entities under the environment wait for its first healthy
 * result (see [BaseHealthCheckJob]).
 *
 * An installation with no AWS account provisions no bucket, so there is nothing to miss and the
 * environment is healthy; see [EnvironmentDiffJob] for the same reasoning on status. So is an
 * environment not yet provisioned with its bucket - see
 * [EnvironmentService.provisionedBackupBucket].
 *
 * A loss is reported on the second miss: S3 takes an answer back moments after giving it, so one
 * miss is `unknown` and only a miss that survives the next check is `unhealthy`.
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
    /**
     * Stopped with the diff and apply when the delete is asked for; this is the backstop for a
     * stop that missed it, so what is being destroyed is not probed until the next restart.
     */
    override fun isDeletionRequested(entity: EnvironmentEntity) = entity.deletionRequested != null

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

                // A bucket that went missing stays missing, so the first miss reports only that
                // it could not be told and the check runs again at the faster failed cadence. A
                // second miss is the loss; the lookup confirms an absence before reporting one.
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
