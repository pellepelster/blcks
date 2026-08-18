package de.solidblocks.cloud.ansible.kotest

import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties

data class PostgresConnection(
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    val database: String = "postgres",
    val sslProperties: Map<String, String> = emptyMap(),
) {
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

fun String.postgresConnection(
    port: Int,
    user: String,
    password: String,
    database: String = "postgres",
    sslProperties: Map<String, String> = emptyMap(),
): PostgresConnection = PostgresConnection(this, port, user, password, database, sslProperties)
