package de.solidblocks.cloud.backend.server.model

import java.util.UUID

data class AssignServerDeploymentRequest(
    val deployment: UUID,
)
