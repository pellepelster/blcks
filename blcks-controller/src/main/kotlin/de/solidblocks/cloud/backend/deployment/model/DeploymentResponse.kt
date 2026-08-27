package de.solidblocks.cloud.backend.deployment.model

import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Instant

data class DeploymentResponse(
    val id: String,
    val resourceId: String,
    val service: DeploymentServiceResponse,
    val server: DeploymentServerResponse?,
    val environment: DeploymentEnvironmentResponse,
    val version: Int,
    val status: DeploymentStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val supersededBy: String?,
)

data class DeploymentServiceResponse(
    val id: String,
    val name: String,
    val type: String,
)

data class DeploymentServerResponse(
    val id: String,
    val resourceId: String,
    val name: String,
)

data class DeploymentEnvironmentResponse(
    val id: String,
    val name: String,
    val tenant: String,
)

fun DeploymentEntity.toResponse() =
    DeploymentResponse(
        id = id.uuid.toString(),
        resourceId = resourceId.id,
        service = DeploymentServiceResponse(service.id.uuid.toString(), service.name.name, service.type),
        server = server?.let { DeploymentServerResponse(it.id.uuid.toString(), it.resourceId.id, it.name.name) },
        environment =
            DeploymentEnvironmentResponse(
                environment.id.uuid.toString(),
                environment.name.name,
                environment.tenant.name.name,
            ),
        version = version,
        status = status.status,
        statusTone = status.status.tone,
        health = health.status.name,
        created = created,
        supersededBy = supersededBy?.resourceId?.id,
    )
