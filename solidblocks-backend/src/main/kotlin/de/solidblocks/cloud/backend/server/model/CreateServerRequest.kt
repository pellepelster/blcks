package de.solidblocks.cloud.backend.server.model

data class CreateServerRequest(
    val name: String,
    val serverType: String,
)
