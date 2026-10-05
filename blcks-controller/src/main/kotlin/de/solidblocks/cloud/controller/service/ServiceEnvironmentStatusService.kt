package de.solidblocks.cloud.controller.service

import de.solidblocks.base.SolidblocksDeploymentsConfiguration
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.service.model.ServiceEnvironmentStatusResponse
import de.solidblocks.cloud.controller.service.model.toEnvironmentStatusResponse
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

@Component
class ServiceEnvironmentStatusService(
    private val deploymentService: DeploymentService,
    private val deploymentsConfiguration: SolidblocksDeploymentsConfiguration,
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
) {
    fun forService(
        service: ServiceId,
        permissions: ResourcePermissions,
        now: Instant = Instant.now(),
    ): List<ServiceEnvironmentStatusResponse> = deploymentService.listActive(service, permissions).toResponses(now)

    fun forTenant(
        tenant: TenantId,
        permissions: ResourcePermissions,
        now: Instant = Instant.now(),
    ): Map<String, List<ServiceEnvironmentStatusResponse>> =
        deploymentService
            .listActive(tenant, permissions)
            .groupBy {
                it.service.id.uuid
                    .toString()
            }.mapValues { (_, deployments) -> deployments.toResponses(now) }

    private fun List<DeploymentEntity>.toResponses(now: Instant) =
        sortedBy { it.environment.name.name }.map {
            it.toEnvironmentStatusResponse(
                staleAfter(),
                now,
                serviceManagerRegistry.capabilities(it.service.type).supportsHealthCheck,
            )
        }

    private fun staleAfter(): Duration = Duration.ofSeconds(deploymentsConfiguration.healthCheckInterval.toLong() * STALE_HEALTH_INTERVALS)

    companion object {
        const val STALE_HEALTH_INTERVALS = 4L
    }
}
