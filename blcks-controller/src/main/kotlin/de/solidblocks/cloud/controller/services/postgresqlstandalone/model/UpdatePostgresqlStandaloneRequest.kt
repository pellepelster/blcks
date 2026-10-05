package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

data class UpdatePostgresqlStandaloneRequest(
    val databases: List<PostgresqlDatabaseRequest>?,
    val backupRetentionDays: Int? = null,
)

data class PostgresqlDatabaseRequest(
    val name: String,
    val users: List<PostgresqlDatabaseUserRequest> = emptyList(),
)

data class PostgresqlDatabaseUserRequest(
    val name: String,
    val admin: Boolean = false,
    val read: Boolean = false,
    val write: Boolean = false,
)
