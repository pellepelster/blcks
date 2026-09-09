package de.solidblocks.cloud.backend.server.model

import de.solidblocks.cloud.model.servertypes.ServerTypeEntity

data class ServerTypeResponse(
    val id: String,
    val name: String,
    val providerName: String,
    val providerType: String,
    /** What the console shows for the provider, or null when the provider has none. */
    val providerDescription: String?,
    val cpus: Int,
    val memory: Long,
    val diskSize: Long,
    val diskType: String,
)

fun ServerTypeEntity.toResponse() =
    ServerTypeResponse(
        id = id.uuid.toString(),
        name = name.name,
        providerName = provider.name.name,
        providerType = provider.type,
        providerDescription = provider.description,
        cpus = cpus,
        memory = memory,
        diskSize = diskSize,
        diskType = diskType.literal,
    )
