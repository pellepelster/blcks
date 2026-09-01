package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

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
) {
    fun toConfiguration(): Map<String, Any> =
        mapOf(
            VERSION to version.toString(),
            DATABASES to databaseAttributes(databases),
        )

    fun roleNames(): List<String> =
        databases
            .flatMap { database -> listOf(database.name, adminUser(database.name)) + database.users.map { it.name } }
            .distinct()

    companion object {
        const val VERSION = "version"

        const val DATABASES = "databases"
        const val USERS = "users"

        const val NAME = "name"

        const val ADMIN_USER_SUFFIX = "_admin"

        fun adminUser(database: String) = "$database$ADMIN_USER_SUFFIX"

        const val ADMIN = "admin"
        const val READ = "read"
        const val WRITE = "write"

        /**
         * A document without a readable version is refused rather than read as the newest one:
         * the version is what the instance runs, and a default that moves with every release
         * would silently point an existing cluster at another major on its next apply. The
         * create seeds it and the update keeps it, so only a corrupt document lands here.
         */
        fun from(configuration: Map<String, Any?>) =
            PostgresqlStandaloneServiceConfig(
                version =
                    versionOf(configuration[VERSION])
                        ?: throw IllegalStateException("postgresql-standalone configuration names no major version"),
                databases = databasesOf(configuration[DATABASES]),
            )

        private fun versionOf(value: Any?): Int? =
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
