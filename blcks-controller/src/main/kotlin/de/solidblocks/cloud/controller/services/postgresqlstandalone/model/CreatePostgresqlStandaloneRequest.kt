package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

data class CreatePostgresqlStandaloneRequest(
    val name: String,
    val version: Int?,
)
