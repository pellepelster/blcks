package de.solidblocks.model.servertypes

import de.solidblocks.model.entities.NamedEntity
import de.solidblocks.model.entities.ServerTypeId
import de.solidblocks.model.entities.ServerTypeName

data class ServerTypeEntity(
    override val id: ServerTypeId,
    override val name: ServerTypeName,
    val cpus: Int,
    val memory: Long,
    val diskSize: Long,
    val diskType: DiskType,
) : NamedEntity<ServerTypeId, ServerTypeName>
