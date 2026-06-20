package de.solidblocks.cloud.ansible.kotest

import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties

/** Connection coordinates for a PostgreSQL instance under test. */
data class PostgresConnection(
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    val database: String = "postgres",
) {
    /** Opens a JDBC connection (TLS disabled, as the test instances speak plain TCP). */
    fun open(): Connection {
        val properties =
            Properties().apply {
                setProperty("user", user)
                setProperty("password", password)
                setProperty("sslmode", "disable")
            }
        return DriverManager.getConnection("jdbc:postgresql://$host:$port/$database", properties)
    }
}
