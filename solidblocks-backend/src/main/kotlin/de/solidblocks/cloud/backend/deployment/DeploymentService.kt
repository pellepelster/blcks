package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.ServersService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import org.springframework.stereotype.Service

/**
 * Owns the `Deployment` entity; the only code that talks to [DeploymentsRepository]. A deployment
 * targets a service (optionally pinned to one of its configuration versions) onto a server; the
 * target environment is derived from the server, so it depends on [ServicesService] and
 * [ServersService] rather than their repositories.
 */
@Service
class DeploymentService(
    private val deploymentsRepository: DeploymentsRepository,
    private val servicesService: ServicesService,
    private val serversService: ServersService,
    private val activityLogService: ActivityLogService,
) {
    fun list(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.list(permissions)

    fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    fun create(
        service: ServiceId,
        server: ServerId,
        version: Int?,
        permissions: ResourcePermissions,
    ): DeploymentEntity {
        servicesService.get(service, permissions)
            ?: throw IllegalArgumentException("unknown service '${service.uuid}'")

        val serverView =
            serversService.get(server, permissions)
                ?: throw IllegalArgumentException("unknown server '${server.uuid}'")

        val environment =
            (serverView.server as? EnvironmentServerEntity)?.environment?.id
                ?: throw IllegalArgumentException("server '${server.uuid}' is not attached to an environment")

        if (version != null) {
            val versions = servicesService.listConfigurationVersions(service, permissions).orEmpty()
            if (versions.none { it.version == version }) {
                throw IllegalArgumentException("service '${service.uuid}' has no configuration version '$version'")
            }
        }

        val deployment = deploymentsRepository.create(service, server, environment, permissions, version)
        activityLogService.log(
            deployment,
            ActivityLogSeverity.info,
            "deployment of service '${deployment.service.name.name}' (${deployment.resourceId.id}) created",
        )
        return deployment
    }
}
