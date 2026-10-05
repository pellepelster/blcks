package de.solidblocks.cloud.backend.deployment.model

import java.util.UUID

data class CreateDeploymentRequest(
    val service: UUID,
    val environment: UUID,
    val version: Int?,
    val serverType: UUID?,
)
