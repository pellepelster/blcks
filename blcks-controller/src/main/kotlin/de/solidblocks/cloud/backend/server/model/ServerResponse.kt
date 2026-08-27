package de.solidblocks.cloud.backend.server.model

import de.solidblocks.cloud.backend.server.ServerView

data class ServerResponse(
    val id: String,
    val resourceId: String,
    val name: String,
    val serverType: String,
    val providerName: String,
    val providerType: String,
    val cpus: Int,
    val memory: Long,
    val diskSize: Long,
    val diskType: String,
    val environment: String?,
    val environmentId: String?,
)

fun ServerView.toResponse() =
    ServerResponse(
        id = server.id.uuid.toString(),
        resourceId = server.resourceId.id,
        name = server.name.name,
        serverType = serverType.name.name,
        providerName = serverType.provider.name.name,
        providerType = serverType.provider.type,
        cpus = serverType.cpus,
        memory = serverType.memory,
        diskSize = serverType.diskSize,
        diskType = serverType.diskType.literal,
        environment = environment?.name?.name,
        environmentId = environment?.id?.uuid?.toString(),
    )
