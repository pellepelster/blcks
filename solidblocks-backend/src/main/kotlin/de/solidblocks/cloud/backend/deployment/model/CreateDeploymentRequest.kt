package de.solidblocks.cloud.backend.deployment.model

import java.util.UUID

data class CreateDeploymentRequest(
    val service: UUID,
    val server: UUID,
    val version: Int?,
)
