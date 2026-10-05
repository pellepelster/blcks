package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Duration
import java.time.Instant

data class ServiceStatusResponse(
    val environments: List<ServiceEnvironmentStatusResponse>,
)

data class ServiceEnvironmentStatusResponse(
    val deployment: String,
    val environment: NamedResourceReferenceResponse,
    val version: Int,
    val status: DeploymentStatus,
    val statusTone: StatusTone,
    val health: String,
    val healthTimestamp: Instant?,
    val statusTimestamp: Instant?,
)

fun DeploymentEntity.toEnvironmentStatusResponse(
    staleAfter: Duration,
    now: Instant,
    healthChecked: Boolean,
): ServiceEnvironmentStatusResponse {
    val read = health.timestamp.takeIf { it.isAfter(Instant.EPOCH) }
    val stale = read != null && Duration.between(read, now) > staleAfter

    return ServiceEnvironmentStatusResponse(
        deployment = id.uuid.toString(),
        environment =
            NamedResourceReferenceResponse(
                id = environment.id.uuid.toString(),
                resourceId = environment.resourceId.id,
                name = environment.name.name,
            ),
        version = version,
        status = status.status,
        statusTone = status.status.tone,
        health = reportedHealth(if (stale) HealthStatus.unknown else health.status, healthChecked),
        healthTimestamp = read,
        statusTimestamp = status.timestamp.takeIf { it.isAfter(Instant.EPOCH) },
    )
}
