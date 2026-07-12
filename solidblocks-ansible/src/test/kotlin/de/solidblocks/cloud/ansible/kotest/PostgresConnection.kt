package de.solidblocks.cloud.ansible.kotest

import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties

/**
 * Connection coordinates for a PostgreSQL instance under test. TLS is disabled
 * unless [sslProperties] are given (e.g. `sslmode`, `sslrootcert`, `sslcert`,
 * `sslkey`).
 */
data class PostgresConnection(
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    val database: String = "postgres",
    val sslProperties: Map<String, String> = emptyMap(),
) {
    /** Opens a JDBC connection. */
    fun open(): Connection {
        val properties =
            Properties().apply {
                setProperty("user", user)
                setProperty("password", password)
                setProperty("sslmode", "disable")
                sslProperties.forEach { (key, value) -> setProperty(key, value) }
            }
        return DriverManager.getConnection("jdbc:postgresql://$host:$port/$database", properties)
    }
}

/** Builds a [PostgresConnection] to [port] on the receiver host, e.g. `vm.ip.postgresConnection(5432, "rds", "secret")`. */
fun String.postgresConnection(
    port: Int,
    user: String,
    password: String,
    database: String = "postgres",
    sslProperties: Map<String, String> = emptyMap(),
): PostgresConnection = PostgresConnection(this, port, user, password, database, sslProperties)
