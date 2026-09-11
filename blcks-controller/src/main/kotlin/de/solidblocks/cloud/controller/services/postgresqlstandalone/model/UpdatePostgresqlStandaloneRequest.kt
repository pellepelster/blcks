package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

/**
 * What is editable about a postgresql-standalone service: the databases it holds, each with the
 * users that may reach it, and how far back its backups reach. The name and the major version are
 * chosen on create.
 *
 * A null field leaves the stored one untouched; a posted list replaces it whole, empty included.
 *
 * Removing a database or a user here only stops blcks reconciling it. Neither is dropped on the
 * instance, because a database is the data in it.
 */
data class UpdatePostgresqlStandaloneRequest(
    val databases: List<PostgresqlDatabaseRequest>?,
    /**
     * How far back a restore may reach, in days, within the bounds
     * `PostgresqlStandaloneServiceConfig.RETENTION_RANGE`.
     *
     * Lowering it deletes backups beyond the new window at the next rollout, and raising it cannot
     * bring back what is already expired. A raised window is also not true straight away: the
     * repository reaches it one full backup at a time.
     */
    val backupRetentionDays: Int? = null,
)

/**
 * One database, with the users that may reach it. Its owner is a login role of the same name,
 * created with it, and is not one of [users].
 */
data class PostgresqlDatabaseRequest(
    val name: String,
    val users: List<PostgresqlDatabaseUserRequest> = emptyList(),
)

/**
 * One login role, and what it may do in the database it is listed under. The three permissions are
 * independent, and admin carries read and write. The same name under two databases is one role with
 * a grant on each, because a PostgreSQL role belongs to the cluster.
 */
data class PostgresqlDatabaseUserRequest(
    val name: String,
    val admin: Boolean = false,
    val read: Boolean = false,
    val write: Boolean = false,
)
