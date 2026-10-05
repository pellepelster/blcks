package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

data class PostgresqlDatabaseInfo(
    val name: String,
    val owner: String,
    val encoding: String,
    val collate: String,
    val ctype: String,
    val sizeBytes: Long,
)

data class PostgresqlCluster(
    val serverVersion: String,
    val databases: List<PostgresqlDatabaseInfo>,
)
