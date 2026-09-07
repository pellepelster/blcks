package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentResourceId
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import java.time.Instant

/**
 * A service as it exists in one environment: the pair a deployment targets, and the owner of what
 * has to outlive a single deployment.
 *
 * The next deployment supersedes this one, so the server the pair runs on and the secrets its
 * clients hold cannot be tied to a deployment. Scoping them to the service is the other extreme:
 * every environment would share one superuser password.
 *
 * The row is created by the first deployment of the pair and lives as long as the pair.
 */
data class ServiceEnvironmentEntity(
    override val id: ServiceEnvironmentId,
    override val resourceId: ServiceEnvironmentResourceId,
    val service: ServiceEntityReference,
    val environment: EnvironmentEntityReference,
    /**
     * The placement of the pair: the servers it runs on, and the part each plays. Chosen by the
     * first deployment and kept by every later one, so a redeploy lands on the servers the pair
     * has. Empty for a type on shared infrastructure, and until a first deployment picks a server.
     *
     * A slot whose machine an undeploy destroyed stays in the list and is vacant: it waits for the
     * machine the next deployment brings.
     */
    val servers: List<ServiceEnvironmentServerEntity>,
    val created: Instant,
    val updated: Instant?,
) : ResourceEntity<ServiceEnvironmentId, ServiceEnvironmentResourceId> {
    /**
     * The one slot this pair runs on, or null while it has none - a pair whose machine was
     * destroyed included, because its slot waits for the next deployment's machine. A pair fills
     * one slot today, so this reads the only one; it goes when a service can run on several
     * servers.
     */
    val serverSlot: ServiceEnvironmentServerEntity? get() = servers.firstOrNull { !it.vacant }

    /** The machine of [serverSlot]; see there for what null means. */
    val server: ServerEntityReference? get() = serverSlot?.server

    /**
     * Whether the machine the pair has is being destroyed. A deployment onto it is refused until it
     * is gone, so a caller that offers a deployment says wait rather than offering one the backend
     * turns down.
     */
    val serverDeleting: Boolean get() = serverSlot?.deleting == true

    override fun logText() = "service '${service.name.name}' in environment '${environment.name.name}'"
}
