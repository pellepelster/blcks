package de.solidblocks.cloud.controller.admin.model

import de.solidblocks.cloud.model.servertypes.ServerTypeEntity

data class AdminServerTypeResponse(
    val name: String,
    val provider: String,
    val cpus: Int,
    val memory: Long,
    val diskSize: Long,
    val diskType: String,
)

fun ServerTypeEntity.toResponse() =
    AdminServerTypeResponse(
        name = name.name,
        provider = provider.name.name,
        cpus = cpus,
        memory = memory,
        diskSize = diskSize,
        diskType = diskType.literal,
    )
