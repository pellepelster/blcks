package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentServerId
import de.solidblocks.cloud.model.references.ServerEntityReference
import java.time.Instant

/**
 * One placement slot of a service/environment pair: a server the pair runs on, and the part it
 * plays for the service.
 *
 * A slot outlives a deployment, so a redeploy lands on the servers the pair already has, which is
 * why the placement hangs off the pair. Every deployment writes one instance per slot.
 *
 * [role] and [index] name the slot inside the pair, and
 * [de.solidblocks.cloud.model.ModelConstants] makes the server name from them. The index is
 * stable: a server that goes does not renumber the ones that stay.
 *
 * The wireguard identity is kept under the slot rather than the server, because a connect device is
 * told to expect it and a replacement server has to answer with the same one.
 */
data class ServiceEnvironmentServerEntity(
    override val id: ServiceEnvironmentServerId,
    val serviceEnvironment: ServiceEnvironmentId,
    val server: ServerEntityReference,
    val role: String,
    val index: Int,
    val created: Instant,
    val updated: Instant?,
) : Entity<ServiceEnvironmentServerId> {
    override fun logText() = "server '${server.name.name}' as slot $role/$index"
}
