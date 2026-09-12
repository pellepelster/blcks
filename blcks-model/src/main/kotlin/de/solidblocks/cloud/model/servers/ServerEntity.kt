package de.solidblocks.cloud.model.servers

import de.solidblocks.base.entities.DeletableEntity
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import java.time.Instant

/**
 * A server is in one of three assignment states, each its own subtype: unassigned
 * ([ServerEntity]), assigned to a tenant ([TenantServerEntity]) or assigned to an environment
 * ([EnvironmentServerEntity], whose tenant comes through the environment).
 */
sealed interface BaseServerEntity :
    NamedResourceEntity<ServerId, ServerResourceId, ServerName>,
    DeletableEntity {
    val serverType: ServerTypeEntityReference
    val ipAddressV4: String?
    val ipAddressV6: String?

    /**
     * When a tenant asked for the machine to be destroyed; null while nobody did. The server's own
     * reconcile loop then destroys it and sets [deleted] once it is gone. A server whose delete was
     * asked for is still active - it holds its machine until the destroy is through.
     */
    override val deletionRequested: Instant?

    /** When the destroy was complete; null before. A server with it set is history. */
    override val deleted: Instant?
}

data class ServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    override val name: ServerName,
    override val serverType: ServerTypeEntityReference,
    override val ipAddressV4: String?,
    override val ipAddressV6: String?,
    override val deletionRequested: Instant? = null,
    override val deleted: Instant? = null,
) : BaseServerEntity {
    /** Unassigned, assigned to a tenant or to an environment - all three are servers. */
    override fun logText() = "server '${name.name}'"
}

data class TenantServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    override val name: ServerName,
    override val serverType: ServerTypeEntityReference,
    override val ipAddressV4: String?,
    override val ipAddressV6: String?,
    val tenant: TenantEntityReference,
    override val deletionRequested: Instant? = null,
    override val deleted: Instant? = null,
) : BaseServerEntity {
    /** Unassigned, assigned to a tenant or to an environment - all three are servers. */
    override fun logText() = "server '${name.name}'"
}

data class EnvironmentServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    override val name: ServerName,
    override val serverType: ServerTypeEntityReference,
    override val ipAddressV4: String?,
    override val ipAddressV6: String?,
    val environment: EnvironmentEntityReference,
    override val deletionRequested: Instant? = null,
    override val deleted: Instant? = null,
    /**
     * The address the machine holds on the private network of its environment. Given when the
     * server is made and not changed, thus a re-created machine comes back at the same address.
     * Null for a server whose provider has no network of ours, which is every libvirt domain.
     *
     * This is what blcks wants, not what a machine reports: nothing reads it back from a machine,
     * and no API answers it. See [de.solidblocks.cloud.model.network.PrivateNetwork].
     */
    val privateIp: String? = null,
) : BaseServerEntity,
    HasEntityStatus<ServerStatus> {
    // No status field: the diff and apply jobs write a server's status, and the deployment jobs
    // read it back through the parent gate rather than through the entity.
    override val statusType get() = ServerStatus::class

    /** Unassigned, assigned to a tenant or to an environment - all three are servers. */
    override fun logText() = "server '${name.name}'"
}
