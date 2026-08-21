package de.solidblocks.cloud.backend.deployment.model

import java.util.UUID

data class CreateDeploymentRequest(
    val service: UUID,
    val environment: UUID,
    val version: Int?,
    /** Server type for the target server, only on the first deployment of a service/environment pair. */
    val serverType: String?,
)
