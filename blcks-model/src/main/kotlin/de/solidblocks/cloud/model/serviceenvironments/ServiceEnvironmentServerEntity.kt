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
 *
 * A slot outlives its machine too: an undeploy destroys the machine and leaves the slot [vacant],
 * and the next deployment of the pair takes the slot over with the machine it brings.
 */
data class ServiceEnvironmentServerEntity(
    override val id: ServiceEnvironmentServerId,
    val serviceEnvironment: ServiceEnvironmentId,
    val server: ServerEntityReference,
    val role: String,
    val index: Int,
    /** When the machine in the slot was destroyed; null while the slot has a machine. */
    val serverDeleted: Instant?,
    /** When the destroy of the machine in the slot was asked for; null while none was. */
    val serverDeletionRequested: Instant?,
    val created: Instant,
    val updated: Instant?,
) : Entity<ServiceEnvironmentServerId> {
    /**
     * Whether the slot waits for a machine. The pair is not placed on a vacant slot, so the next
     * deployment brings a machine and takes the slot over - and with it the wireguard identity the
     * connect devices of the pair already trust.
     */
    val vacant: Boolean get() = serverDeleted != null

    /**
     * Whether the machine in the slot is on its way out. The slot is not vacant yet - the machine
     * is still there - but a deployment onto it is refused until the destroy went through, so a
     * caller that offers a deployment has to tell this apart from a slot that is simply taken.
     */
    val deleting: Boolean get() = !vacant && serverDeletionRequested != null

    override fun logText() = "server '${server.name.name}' as slot $role/$index"
}
