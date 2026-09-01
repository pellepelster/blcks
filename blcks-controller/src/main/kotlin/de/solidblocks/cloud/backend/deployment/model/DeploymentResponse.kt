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
    /**
     * Whether this type can export what it holds, which is what decides if the deployment
     * offers an "Exports" tab at all. Answered here rather than by a list of type names the
     * frontend keeps: only the type's manager knows, and a copy of that would go stale the
     * first time a type gains or loses the ability.
     */
    val supportsTakeout: Boolean,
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

/** [supportsTakeout] is the service manager's answer for this deployment's type; see the field. */
fun DeploymentEntity.toResponse(supportsTakeout: Boolean) =
    DeploymentResponse(
        id = id.uuid.toString(),
        resourceId = resourceId.id,
        service =
            DeploymentServiceResponse(
                service.id.uuid.toString(),
                service.name.name,
                service.type,
                supportsTakeout,
            ),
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
