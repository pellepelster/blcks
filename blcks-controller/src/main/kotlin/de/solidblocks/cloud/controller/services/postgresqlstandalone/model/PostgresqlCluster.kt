package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

/**
 * One database as the cluster describes it, before anything has been dumped out of it. The size is
 * what the cluster holds, not what a dump of it comes to - a compressed dump is a fraction of it.
 */
data class PostgresqlDatabaseInfo(
    val name: String,
    val owner: String,
    val encoding: String,
    val collate: String,
    val ctype: String,
    val sizeBytes: Long,
)

/** What a running cluster says about itself when asked what there is to export. */
data class PostgresqlCluster(
    val serverVersion: String,
    val databases: List<PostgresqlDatabaseInfo>,
)
