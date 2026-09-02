package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentInstanceId
import de.solidblocks.base.entities.DeploymentInstanceResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import java.time.Instant

/**
 * One rollout on one machine.
 *
 * A deployment is the rollout of a service/environment pair and holds what is the same on every
 * machine: the configuration version, the supersede chain and the undeploy request. An instance is
 * what actually ran on one machine. Everything a rollout does to a machine is for one machine at a
 * time - one ansible run, one marker scope, one callback secret, one ssh session, one metrics
 * series - so the instance is the row those belong to.
 *
 * [role] and [index] are copied from the placement slot the instance rolled out to, so a reader
 * knows which part of the service a machine is without going back to the pair, and a superseded
 * instance still says what it was.
 *
 * Today a deployment has exactly one instance, and [DeploymentEntity.server] is read from it.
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
