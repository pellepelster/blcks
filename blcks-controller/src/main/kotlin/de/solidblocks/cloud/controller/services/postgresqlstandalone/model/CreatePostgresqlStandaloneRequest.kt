package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

/**
 * What a PostgreSQL instance is made of, and both parts are set on create only: the name, and the
 * major version the instance runs. A null version takes the newest one that can be chosen.
 */
data class CreatePostgresqlStandaloneRequest(
    val name: String,
    val version: Int?,
)
