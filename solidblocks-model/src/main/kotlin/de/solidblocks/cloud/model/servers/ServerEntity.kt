package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ResourceEntity
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.TenantId

data class ServerEntity(
    override val id: ServerId,
    override val resourceId: ServerResourceId,
    val name: String,
    val serverType: ServerTypeId,
    val tenant: TenantId?,
    val environment: EnvironmentId?,
    val serverStatus: ServerStatus,
) : ResourceEntity<ServerId, ServerResourceId>
