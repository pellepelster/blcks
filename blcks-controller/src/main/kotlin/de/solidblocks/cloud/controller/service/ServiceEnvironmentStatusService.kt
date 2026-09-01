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

/**
 * What a service is doing, environment by environment, for everything that shows a service.
 *
 * A service entity carries a status and a health of its own and neither says anything: the jobs
 * behind them report `ok` and `healthy` for every service whatever runs (see `ServiceDiffJob` and
 * `ServiceHealthCheckJob`). What a reader means by "is my service alright" is what its deployments
 * report, and a deployment is always of one environment - so that is what every view and every
 * list is answered with, from here, and the service's own pair is exposed nowhere.
 */
@Component
class ServiceEnvironmentStatusService(
    private val deploymentService: DeploymentService,
    private val deploymentsConfiguration: SolidblocksDeploymentsConfiguration,
    // lazy: the registry holds the managers, and one of them reaches back into deployments
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
) {
    /** Every environment one service runs in. Empty while it runs nowhere. */
    fun forService(
        service: ServiceId,
        permissions: ResourcePermissions,
        now: Instant = Instant.now(),
    ): List<ServiceEnvironmentStatusResponse> = deploymentService.listActive(service, permissions).toResponses(now)

    /**
     * The same for every service of a tenant, indexed by the service it belongs to: a list of any
     * size costs this one read rather than a lookup per row. A service that runs nowhere is absent
     * from the map, so callers read it as the empty list.
     */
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

    /** Superseded deployments never reach here: their machine is gone and their jobs with it. */
    private fun List<DeploymentEntity>.toResponses(now: Instant) =
        sortedBy { it.environment.name.name }.map {
            // a type that takes no readings reports that, rather than the `unknown` of a reading
            // that was taken and told nothing
            it.toEnvironmentStatusResponse(
                staleAfter(),
                now,
                serviceManagerRegistry.capabilities(it.service.type).supportsHealthCheck,
            )
        }

    /**
     * How old a health reading may be before it is reported as unknown: several rounds of the
     * check that writes it, so a single missed run is not called a loss of contact, and a check
     * that stopped for good does not leave its last answer standing.
     */
    private fun staleAfter(): Duration = Duration.ofSeconds(deploymentsConfiguration.healthCheckInterval.toLong() * STALE_HEALTH_INTERVALS)

    companion object {
        /** Rounds of the health check a reading may miss before it is reported as unknown. */
        const val STALE_HEALTH_INTERVALS = 4L
    }
}
