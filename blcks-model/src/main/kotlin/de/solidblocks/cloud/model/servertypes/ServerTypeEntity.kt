package de.solidblocks.cloud.model.servertypes

import de.solidblocks.base.entities.NamedEntity
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.cloud.model.providers.ProviderEntity

data class ServerTypeEntity(
    override val id: ServerTypeId,
    override val name: ServerTypeName,
    val provider: ProviderEntity,
    val cpus: Int,
    val memory: Long,
    val diskSize: Long,
    val diskType: DiskType,
) : NamedEntity<ServerTypeId, ServerTypeName> {
    override fun logText() = "server type '${name.name}'"
}
