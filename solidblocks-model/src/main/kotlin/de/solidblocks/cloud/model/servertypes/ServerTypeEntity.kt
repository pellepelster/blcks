package de.solidblocks.cloud.model.servertypes

import de.solidblocks.cloud.model.entities.NamedEntity
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.providers.ProviderEntity

data class ServerTypeEntity(
    override val id: ServerTypeId,
    override val name: ServerTypeName,
    val provider: ProviderEntity,
    val cpus: Int,
    val memory: Long,
    val diskSize: Long,
    val diskType: DiskType,
) : NamedEntity<ServerTypeId, ServerTypeName>
