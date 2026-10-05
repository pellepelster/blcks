package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentInstanceId
import de.solidblocks.base.entities.DeploymentInstanceResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import java.time.Instant

data class DeploymentInstanceEntity(
    override val id: DeploymentInstanceId,
    override val resourceId: DeploymentInstanceResourceId,
    val deployment: DeploymentEntityReference,
    val server: ServerEntityReference,
    val role: String,
    val index: Int,
    val created: Instant,
    val updated: Instant?,
) : ResourceEntity<DeploymentInstanceId, DeploymentInstanceResourceId> {
    override fun logText() = "deployment (${deployment.resourceId.id}) on server '${server.name.name}'"
}
