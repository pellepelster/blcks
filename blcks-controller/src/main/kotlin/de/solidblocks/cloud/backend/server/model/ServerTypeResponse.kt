package de.solidblocks.cloud.backend.server.model

data class ServerTypeResponse(
    val id: String,
    val name: String,
    val providerName: String,
    val providerType: String,
    val cpus: Int,
    val memory: Long,
    val diskSize: Long,
    val diskType: String,
)
