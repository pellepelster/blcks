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

        const val BACKUP_RETENTION_DAYS = "backupRetentionDays"

        val RETENTION_RANGE =
            PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS..PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS

        const val DATABASES = "databases"

        const val MAX_DATABASES = 10

        const val USERS = "users"

        const val NAME = "name"

        const val ADMIN_USER_SUFFIX = "_admin"

        fun adminUser(database: String) = "$database$ADMIN_USER_SUFFIX"

        const val ADMIN = "admin"
        const val READ = "read"
        const val WRITE = "write"

        fun from(configuration: Map<String, Any?>) =
            PostgresqlStandaloneServiceConfig(
                version =
                    intOf(configuration[VERSION])
                        ?: throw IllegalStateException("postgresql-standalone configuration names no major version"),
                databases = databasesOf(configuration[DATABASES]),
                backupRetentionDays = retentionOf(configuration[BACKUP_RETENTION_DAYS]),
            )

        private fun retentionOf(value: Any?): Int =
            (intOf(value) ?: PgbackrestRetention.DEFAULT_RECOVERY_WINDOW_DAYS)
                .coerceIn(RETENTION_RANGE)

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
