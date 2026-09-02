package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentResourceId
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import java.time.Instant

/**
 * A service as it exists in one environment: the pair a deployment targets, and the owner of
 * everything about that pair which has to outlive a single rollout.
 *
 * A deployment is one rollout and the next supersedes it. The machine the pair runs on and the
 * secrets its clients already hold cannot be tied to that, so they hang here instead. Scoping them
 * to the service would be the other extreme, and was what the code did before: every environment of
 * a service then shared one superuser password, so a dev deployment held the prod credential.
 *
 * The row is created by the first deployment of the pair and lives as long as the pair does.
 */
data class ServiceEnvironmentEntity(
    override val id: ServiceEnvironmentId,
    override val resourceId: ServiceEnvironmentResourceId,
    val service: ServiceEntityReference,
    val environment: EnvironmentEntityReference,
    /**
     * The placement of the pair: the machines it runs on, and the part each one plays. Chosen by
     * the first deployment and kept by every later one, so a redeploy lands on the machines the
     * pair already has.
     *
     * Empty for a service type that runs on shared infrastructure, and until a first deployment
     * picks a machine.
     */
    val servers: List<ServiceEnvironmentServerEntity>,
    val created: Instant,
    val updated: Instant?,
) : ResourceEntity<ServiceEnvironmentId, ServiceEnvironmentResourceId> {
    /**
     * The one machine this pair runs on, or null while it has none.
     *
     * A pair fills exactly one slot today, so this reads the only one there is. It is what every
     * caller that assumes one machine per pair uses, and it is the thing that goes when a service
     * can run on several machines.
     */
    val server: ServerEntityReference? get() = servers.firstOrNull()?.server

    override fun logText() = "service '${service.name.name}' in environment '${environment.name.name}'"
}
