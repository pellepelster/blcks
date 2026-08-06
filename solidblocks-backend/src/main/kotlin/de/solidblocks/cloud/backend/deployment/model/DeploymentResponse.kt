package de.solidblocks.cloud.backend.deployment.model

import java.time.Instant

data class DeploymentResponse(
    val id: String,
    val resourceId: String,
    val service: DeploymentServiceResponse,
    val servers: List<DeploymentServerResponse>,
    val environment: DeploymentEnvironmentResponse,
    val version: Int?,
    val status: String,
    val health: String,
    val created: Instant,
    val supersededBy: String?,
)

data class DeploymentServiceResponse(
    val id: String,
    val name: String,
    val type: String,
)

data class DeploymentServerResponse(
    val id: String,
    val resourceId: String,
)

data class DeploymentEnvironmentResponse(
    val id: String,
    val name: String,
    val tenant: String,
)
