package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import de.solidblocks.cloud.ansible.roles.PgbackrestRetention

data class PostgresqlDatabaseConfiguration(
    val name: String,
    val users: List<PostgresqlDatabaseUserConfiguration>,
)

data class PostgresqlDatabaseUserConfiguration(
    val name: String,
    val admin: Boolean,
    val read: Boolean,
    val write: Boolean,
)

data class PostgresqlStandaloneServiceConfig(
    val version: Int,
    val databases: List<PostgresqlDatabaseConfiguration>,
    /**
     * How far back a restore of this service's instances may reach, in days. One setting for the
     * service, so its instances answer for the same window in every environment it runs in.
     */
    val backupRetentionDays: Int = PgbackrestRetention.DEFAULT_RECOVERY_WINDOW_DAYS,
) {
    init {
        require(backupRetentionDays in RETENTION_RANGE) {
            "the recovery window must be between ${RETENTION_RANGE.first} and ${RETENTION_RANGE.last} days, " +
                "was $backupRetentionDays"
        }
    }

    fun toConfiguration(): Map<String, Any> =
        mapOf(
            VERSION to version.toString(),
            DATABASES to databaseAttributes(databases),
            BACKUP_RETENTION_DAYS to backupRetentionDays.toString(),
        )

    fun roleNames(): List<String> =
        databases
            .flatMap { database -> listOf(database.name, adminUser(database.name)) + database.users.map { it.name } }
            .distinct()

    companion object {
        const val VERSION = "version"

        /**
         * Named after the response field, like every other attribute: the editor populates its
         * form from the response object by attribute name, so an attribute the response does not
         * carry under that name renders empty.
         */
        const val BACKUP_RETENTION_DAYS = "backupRetentionDays"

        /** What a caller may choose as the recovery window, in days. */
        val RETENTION_RANGE =
            PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS..PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS

        const val DATABASES = "databases"

        /**
         * How many databases one instance takes. Each database is a provisioner resource that is
         * rebuilt on every diff tick, so the count is bounded and enforced in the api, not only in
         * the console.
         */
        const val MAX_DATABASES = 10

        const val USERS = "users"

        const val NAME = "name"

        const val ADMIN_USER_SUFFIX = "_admin"

        fun adminUser(database: String) = "$database$ADMIN_USER_SUFFIX"

        const val ADMIN = "admin"
        const val READ = "read"
        const val WRITE = "write"

        /**
         * A document without a readable version is refused rather than read as the newest: the
         * version is what the instance runs, and a default that moved with every release would
         * point an existing cluster at another major. Only a corrupt document lands here.
         */
        fun from(configuration: Map<String, Any?>) =
            PostgresqlStandaloneServiceConfig(
                version =
                    intOf(configuration[VERSION])
                        ?: throw IllegalStateException("postgresql-standalone configuration names no major version"),
                databases = databasesOf(configuration[DATABASES]),
                // Unlike the version, an absent window is read as the default rather than refused.
                // Every document written before the setting existed has no such key, and the
                // default is what those instances were already given.
                backupRetentionDays = retentionOf(configuration[BACKUP_RETENTION_DAYS]),
            )

        /**
         * The stored window, clamped into range.
         *
         * Clamped and not refused: the bounds are a product decision and may move, and a document
         * written under wider bounds must not make its service unreadable. A value out of range
         * costs the service the window it asked for, never the service itself.
         */
        private fun retentionOf(value: Any?): Int =
            (intOf(value) ?: PgbackrestRetention.DEFAULT_RECOVERY_WINDOW_DAYS)
                .coerceIn(RETENTION_RANGE)

        /** A stored number, whether it was written as a number or as a string. */
        private fun intOf(value: Any?): Int? =
            when (value) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull()
                else -> null
            }

        fun databaseAttributes(databases: List<PostgresqlDatabaseConfiguration>): List<Map<String, Any>> =
            databases.map { database ->
                mapOf(
                    NAME to database.name,
                    USERS to
                        database.users.map {
                            mapOf(NAME to it.name, ADMIN to it.admin, READ to it.read, WRITE to it.write)
                        },
                )
            }

        private fun databasesOf(value: Any?): List<PostgresqlDatabaseConfiguration> =
            (value as? List<*>).orEmpty().mapNotNull { entry ->
                val item = entry as? Map<*, *> ?: return@mapNotNull null
                val name = (item[NAME] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PostgresqlDatabaseConfiguration(name, usersOf(item[USERS]))
            }

        private fun usersOf(value: Any?): List<PostgresqlDatabaseUserConfiguration> =
            (value as? List<*>).orEmpty().mapNotNull { entry ->
                val item = entry as? Map<*, *> ?: return@mapNotNull null
                val name = (item[NAME] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PostgresqlDatabaseUserConfiguration(name, item[ADMIN] == true, item[READ] == true, item[WRITE] == true)
            }
    }
}
