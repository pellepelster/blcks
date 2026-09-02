package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentServerId
import de.solidblocks.cloud.model.references.ServerEntityReference
import java.time.Instant

/**
 * One placement slot of a service/environment pair: a machine the pair runs on, and the part that
 * machine plays for the service.
 *
 * The slot is what a machine belongs to, and it outlives a rollout. A redeploy lands on the
 * machines the pair already has, which is why the placement hangs off the pair and not off a
 * deployment. Every rollout writes one deployment instance for each slot it rolls out to.
 *
 * [role] and [index] name the slot inside the pair. [de.solidblocks.cloud.model.ModelConstants]
 * makes the name of the machine from them, so the name of a machine says which part of the service
 * it is. The index is stable: a machine that goes does not renumber the ones that stay.
 *
 * The wireguard identity of the machine is kept under the slot rather than under the machine. The
 * identity is what a connect device is told to expect, so a machine that replaces this one has to
 * answer with the same one.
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
