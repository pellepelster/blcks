package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentInstanceId
import de.solidblocks.base.entities.DeploymentInstanceResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import java.time.Instant

/**
 * One deployment on one server.
 *
 * A deployment holds what is the same on every server: the configuration version, the supersede
 * chain and the undeploy request. An instance is what ran on one server, and everything a
 * deployment does to a server is per server - one ansible run, one marker scope, one callback
 * secret, one ssh session, one metrics series - so those belong to the instance.
 *
 * [role] and [index] are copied from the placement slot, so a reader knows which part of the
 * service a server is without going back to the pair, and a superseded instance still says so.
 *
 * Today a deployment has one instance, and [DeploymentEntity.server] is read from it.
 */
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
