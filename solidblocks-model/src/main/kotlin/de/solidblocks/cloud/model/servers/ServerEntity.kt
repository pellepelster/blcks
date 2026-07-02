package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedEntityReference
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.entities.ResourceEntity
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId

data class ServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    val name: String,
    val serverType: NamedEntityReference<ServerTypeId, ServerTypeName>,
    val tenant: NamedResourceEntityReference<TenantId, TenantResourceId, TenantName>?,
    val environment: NamedResourceEntityReference<EnvironmentId, EnvironmentResourceId, EnvironmentName>?,
    val serverStatus: ServerStatus,
) : ResourceEntity<ServerId, ServerResourceId>
