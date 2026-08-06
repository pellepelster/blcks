package de.solidblocks.cloud.backend.server.model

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
    val deployment: ServerDeploymentResponse?,
)

data class ServerDeploymentResponse(
    val id: String,
    val resourceId: String,
)
