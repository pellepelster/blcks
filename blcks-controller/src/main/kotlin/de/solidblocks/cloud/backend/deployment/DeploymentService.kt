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

    /**
     * Every deployment that has not been superseded, i.e. the currently deployed state of
     * each service. Callers needing this for many services at once should use it once and
     * index the result rather than looking up per service.
     */
    fun listActive(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.activeDeployments(permissions)

    /** The service's non-superseded deployments; empty while it has never been deployed. */
    fun listActive(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(service, permissions)

    fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    /**
     * Deploys the service into the environment, pinned to [version] - or, when none is
     * given, to the service's latest configuration version. A service without any
     * configuration versions cannot be deployed.
     */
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

        val versions = servicesService.listConfigurationVersions(service, permissions).orEmpty()
        val effectiveVersion =
            if (version != null) {
                if (versions.none { it.version == version }) {
                    throw IllegalArgumentException("service '${service.uuid}' has no configuration version '$version'")
                }
                version
            } else {
                versions.maxOfOrNull { it.version }
                    ?: throw IllegalArgumentException("service '${service.uuid}' has no configuration versions to deploy")
            }

        val deployment = deploymentsRepository.create(service, environment, permissions, effectiveVersion)
        activityLogService.log(
            deployment,
            ActivityLogSeverity.info,
            "created deployment for service '${deployment.service.name.name}' (${deployment.resourceId.id})",
        )
        return deployment
    }
}
