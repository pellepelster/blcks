package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

/**
 * Owns the `Deployment` entity; the only code that talks to [DeploymentsRepository]. A deployment
 * targets a service (optionally pinned to one of its configuration versions) into an environment;
 * servers attach to a deployment from the server side, so it depends on [ServicesService] and
 * [EnvironmentService] rather than their repositories.
 */
@Service
class DeploymentService(
    private val deploymentsRepository: DeploymentsRepository,
    private val servicesService: ServicesService,
    private val environmentService: EnvironmentService,
    private val activityLogService: ActivityLogService,
) {
    fun list(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.list(permissions)

    fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    fun create(
        service: ServiceId,
        environment: EnvironmentId,
        version: Int?,
        permissions: ResourcePermissions,
    ): DeploymentEntity {
        servicesService.get(service, permissions)
            ?: throw IllegalArgumentException("unknown service '${service.uuid}'")

        environmentService.get(environment, permissions)
            ?: throw IllegalArgumentException("unknown environment '${environment.uuid}'")

        if (version != null) {
            val versions = servicesService.listConfigurationVersions(service, permissions).orEmpty()
            if (versions.none { it.version == version }) {
                throw IllegalArgumentException("service '${service.uuid}' has no configuration version '$version'")
            }
        }

        val deployment = deploymentsRepository.create(service, environment, permissions, version)
        activityLogService.log(
            deployment,
            ActivityLogSeverity.info,
            "deployment of service '${deployment.service.name.name}' (${deployment.resourceId.id}) created",
        )
        return deployment
    }
}
