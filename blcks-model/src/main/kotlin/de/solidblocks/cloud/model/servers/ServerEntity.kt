package de.solidblocks.cloud.model.servers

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
 * A server is in exactly one of three assignment states, each modeled as its own
 * subtype: unassigned ([ServerEntity]), assigned to a tenant ([TenantServerEntity])
 * or assigned to an environment ([EnvironmentServerEntity], tenant implied via the
 * environment).
 */
sealed interface BaseServerEntity : NamedResourceEntity<ServerId, ServerResourceId, ServerName> {
    val serverType: ServerTypeEntityReference
    val ipAddressV4: String?
    val ipAddressV6: String?

    /**
     * When a tenant asked for the machine to be destroyed; null while nobody did. The server's own
     * reconcile loop then destroys it and sets [deleted] once it is gone. A server whose delete was
     * asked for is still active - it holds its machine until the destroy is through.
     */
    val deletionRequested: Instant?

    /** When the destroy was complete; null before. A server with it set is history. */
    val deleted: Instant?

    /** Not deleted: a machine the environment still has. */
    val isActive get() = deleted == null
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
) : BaseServerEntity,
    HasEntityStatus<ServerStatus> {
    // No status field: the diff and apply jobs write a server's status, and the deployment jobs
    // read it back through the parent gate rather than through the entity.
    override val statusType get() = ServerStatus::class

    /** Unassigned, assigned to a tenant or to an environment - all three are servers. */
    override fun logText() = "server '${name.name}'"
}
