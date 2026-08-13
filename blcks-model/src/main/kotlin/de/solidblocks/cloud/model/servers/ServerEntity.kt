package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.NamedEntityReference
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.ResourceEntityReference
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.environments.EnvironmentEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntityReference

/**
 * A server is in exactly one of three assignment states, each modeled as its own
 * subtype: unassigned ([ServerEntity]), assigned to a tenant ([TenantServerEntity])
 * or assigned to an environment ([EnvironmentServerEntity], tenant implied via the
 * environment).
 */
sealed interface BaseServerEntity : NamedResourceEntity<ServerId, ServerResourceId, ServerName> {
    val serverType: NamedEntityReference<ServerTypeId, ServerTypeName>
    val ipAddressV4: String?
    val ipAddressV6: String?
}

data class ServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    override val name: ServerName,
    override val serverType: NamedEntityReference<ServerTypeId, ServerTypeName>,
    override val ipAddressV4: String?,
    override val ipAddressV6: String?,
) : BaseServerEntity

data class TenantServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    override val name: ServerName,
    override val serverType: NamedEntityReference<ServerTypeId, ServerTypeName>,
    override val ipAddressV4: String?,
    override val ipAddressV6: String?,
    val tenant: TenantEntityReference,
) : BaseServerEntity

data class EnvironmentServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    override val name: ServerName,
    override val serverType: NamedEntityReference<ServerTypeId, ServerTypeName>,
    override val ipAddressV4: String?,
    override val ipAddressV6: String?,
    val environment: EnvironmentEntityReference,
    val deployment: ResourceEntityReference<DeploymentId, DeploymentResourceId>?,
) : BaseServerEntity,
    HasEntityStatus<ServerStatus> {
    // No status field: the diff and apply jobs write a server's status, nothing reads it back
    // through the entity. The binding still has to be declared so both jobs share one vocabulary.
    override val statusType get() = ServerStatus::class
}
