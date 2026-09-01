package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Instant

data class ServiceResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    /**
     * What each environment this service runs in reports, by environment name; empty for a service
     * that runs nowhere. The service's own status and health are a constant - the jobs behind them
     * answer `ok` and `healthy` for every service whatever runs - so this is what a reader is shown
     * instead. See [ServiceEnvironmentStatusResponse].
     */
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    /** What the type of this service can do; see [ServiceCapabilitiesResponse]. */
    val capabilities: ServiceCapabilitiesResponse,
)

/**
 * [capabilities] belong to the type, so the caller reads them from the registry and passes them,
 * and [environmentStatus] is what the service's deployments report, which the caller reads too.
 */
fun ServiceEntity.toResponse(
    capabilities: ServiceCapabilitiesResponse,
    environmentStatus: List<ServiceEnvironmentStatusResponse>,
) = ServiceResponse(
    id = id.uuid.toString(),
    name = name.name,
    type = type,
    status = status.status,
    statusTone = status.status.tone,
    health = health.status.name,
    created = created,
    updated = updated,
    capabilities = capabilities,
    environmentStatus = environmentStatus,
)
