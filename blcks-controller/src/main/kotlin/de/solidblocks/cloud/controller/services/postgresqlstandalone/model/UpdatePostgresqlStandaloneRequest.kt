package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

/**
 * What is editable about a postgresql-standalone service: the databases it holds, each with the
 * users that may reach it. The name and the major version are chosen on create and stay.
 *
 * A null list leaves the stored one untouched; a posted list replaces it whole, an empty list
 * included.
 *
 * Removing a database or a user here only stops blcks from reconciling it. Neither is dropped on
 * the instance, because a database is the data in it.
 */
data class UpdatePostgresqlStandaloneRequest(
    val databases: List<PostgresqlDatabaseRequest>?,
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
 * One login role, and what it may do in the database it is listed under. The three permissions
 * are independent, and admin carries read and write with it.
 *
 * The same name under two databases is one role with a grant on each - a PostgreSQL role belongs
 * to the cluster, not to a database.
 */
data class PostgresqlDatabaseUserRequest(
    val name: String,
    val admin: Boolean = false,
    val read: Boolean = false,
    val write: Boolean = false,
)
