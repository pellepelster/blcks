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

@Component
class DeploymentHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: DeploymentsRepository,
    jobConfiguration: SolidblocksDeploymentsConfiguration,
    private val serverService: ServerService,
    private val deploymentSecretService: DeploymentSecretService,
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
    @param:Lazy private val serviceService: ServiceService,
) : BaseHealthCheckJob<DeploymentEntity, DeploymentId>(
        applicationContext,
        repository,
        DeploymentHealthCheckJob::class,
        jobConfiguration,
    ) {
    override fun skipReason(entity: DeploymentEntity): String? =
        if (entityStatusService.wasEver(entity, DeploymentStatus.idle)) {
            null
        } else {
            "the first rollout is not complete"
        }

    override fun healthCheck(
        entity: DeploymentEntity,
        jobData: JobDataMap,
    ): HealthStatus {
        val manager = serviceManagerRegistry.byType(entity.service.type)

        if (manager == null || !manager.supportsHealthCheck) {
            logger.info { "service type '${entity.service.type}' has no health check, nothing to report for ${entity.logText()}" }
            return HealthStatus.unknown
        }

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

    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = entity.server?.asStatusParent()

    override fun entityId(uuid: UUID) = DeploymentId(uuid)
}
