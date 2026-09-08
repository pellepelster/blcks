package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.SolidblocksDeploymentsConfiguration
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.controller.jobs.JobInterruptedException
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.DeploymentUnreachableException
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Asks the service type whether what it deployed answers. The check belongs to the manager of the
 * type, so this job resolves the manager, hands it a [SshDeploymentHealthContext] and records the
 * answer.
 *
 * Whether the machine answers is
 * [de.solidblocks.cloud.backend.server.ServerHealthCheckJob]'s question. This job runs only after
 * that check reported the machine healthy once (see [BaseHealthCheckJob.parentHealthAllowsRun]),
 * so a machine still being provisioned does not make its deployment look broken.
 *
 * The machine answers minutes before the rollout onto it is complete, so the deployment's own first
 * rollout is a gate of this job as well, see [skip].
 *
 * Only a type that declares a health check gets this job, see
 * [de.solidblocks.cloud.controller.service.ServiceManager.supportsHealthCheck].
 */
@Component
class DeploymentHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: DeploymentsRepository,
    jobConfiguration: SolidblocksDeploymentsConfiguration,
    private val serverService: ServerService,
    private val deploymentSecretService: DeploymentSecretService,
    // lazy: the registry holds the managers, and a manager reaches back into the services
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
    @param:Lazy private val serviceService: ServiceService,
) : BaseHealthCheckJob<DeploymentEntity, DeploymentId>(
        applicationContext,
        repository,
        DeploymentHealthCheckJob::class,
        jobConfiguration,
    ) {
    /**
     * Stopped with the diff and apply when the delete is asked for; this is the backstop for a
     * stop that missed it, so a deployment being taken down is not probed until the next restart.
     */
    override fun isDeletionRequested(entity: DeploymentEntity) = entity.deletionRequested != null

    /**
     * Stands aside until the first rollout of this deployment is complete. The machine answers ssh
     * long before ansible installed what the probe looks for, thus a check that runs in that time
     * records an unhealthy that tells nothing about the service. It also moves the job to the
     * faster failed cadence, and writes an error to the activity log of a rollout that is correct.
     *
     * [DeploymentStatus.idle] is that point: the diff found nothing to do, or an apply just
     * finished. The gate asks if the deployment was ever in that status, not if it is in it now.
     * After the first rollout the readings must continue, thus a subsequent apply or a diff that
     * fails does not remove the health of a service that runs. This is the same shape as the parent
     * gate above.
     *
     * A redeploy is a new deployment with a timeline of its own, thus it waits for its own first
     * rollout. This is correct, because a redeploy gets a new machine.
     */
    override fun skip(entity: DeploymentEntity) =
        "the first rollout is not complete".takeUnless { entityStatusService.wasEver(entity, DeploymentStatus.idle) }

    override fun healthCheck(
        entity: DeploymentEntity,
        jobData: JobDataMap,
    ): HealthStatus {
        val manager = serviceManagerRegistry.byType(entity.service.type)

        // The job is scheduled for the types that have a check, so this is a type that lost its
        // manager, or one whose check was taken away while the job was scheduled.
        if (manager == null || !manager.supportsHealthCheck) {
            logger.info { "service type '${entity.service.type}' has no health check, nothing to report for ${entity.logText()}" }
            return HealthStatus.unknown
        }

        // the version the deployment pinned, not the newest one: a probe reads what is deployed
        val configuration =
            serviceService.getConfiguration(entity.service.id, adminPermissions(), entity.version).orEmpty()

        return SshDeploymentHealthContext(
            entity,
            configuration,
            serverService,
            deploymentSecretService,
            ::checkInterrupted,
        ).use { context ->
            try {
                manager.healthCheck(context)
            } catch (e: JobInterruptedException) {
                // the run was abandoned, which is not a health result
                throw e
            } catch (e: DeploymentUnreachableException) {
                logger.info { "${entity.logText()} cannot be reached (${e.message}), reporting no health" }
                HealthStatus.unknown
            } catch (e: Exception) {
                logger.info(e) { "the health check of ${entity.logText()} failed" }
                HealthStatus.unhealthy
            }
        }
    }

    /** No probe of a machine the server has not reconciled yet; a serverless deployment is ungated. */
    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = entity.server?.asStatusParent()

    override fun entityId(uuid: UUID) = DeploymentId(uuid)
}
