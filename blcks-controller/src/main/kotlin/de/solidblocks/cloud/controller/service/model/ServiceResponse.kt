package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Instant

data class ServiceResponse(
    val id: String,
    val resourceId: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    val capabilities: ServiceCapabilitiesResponse,
)

fun ServiceEntity.toResponse(
    capabilities: ServiceCapabilitiesResponse,
    environmentStatus: List<ServiceEnvironmentStatusResponse>,
) = ServiceResponse(
    id = id.uuid.toString(),
    resourceId = resourceId.id,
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
