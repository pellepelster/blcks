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

sealed interface BaseServerEntity :
    NamedResourceEntity<ServerId, ServerResourceId, ServerName>,
    DeletableEntity {
    val serverType: ServerTypeEntityReference
    val ipAddressV4: String?
    val ipAddressV6: String?

    override val deletionRequested: Instant?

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
    val privateIp: String? = null,
) : BaseServerEntity,
    HasEntityStatus<ServerStatus> {
    override val statusType get() = ServerStatus::class

    override fun logText() = "server '${name.name}'"
}
