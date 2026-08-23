package de.solidblocks.cloud.model.servers

import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus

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
}

data class ServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    override val name: ServerName,
    override val serverType: ServerTypeEntityReference,
    override val ipAddressV4: String?,
    override val ipAddressV6: String?,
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
) : BaseServerEntity,
    HasEntityStatus<ServerStatus> {
    // No status field: the diff and apply jobs write a server's status, nothing reads it back
    // through the entity. The binding still has to be declared so both jobs share one vocabulary.
    override val statusType get() = ServerStatus::class

    /** Unassigned, assigned to a tenant or to an environment - all three are servers. */
    override fun logText() = "server '${name.name}'"
}
