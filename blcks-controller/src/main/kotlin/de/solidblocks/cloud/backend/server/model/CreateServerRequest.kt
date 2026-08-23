package de.solidblocks.cloud.backend.server.model

import java.util.UUID

data class CreateServerRequest(
    val name: String,
    val serverType: UUID,
)
