package de.solidblocks.cloud.ansible.kotest

import io.kotest.matchers.Matcher
import io.kotest.matchers.MatcherResult
import io.kotest.matchers.should
import java.sql.DriverManager
import java.sql.SQLException
import java.util.Properties
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Kotest matcher asserting that PostgreSQL on the receiver host accepts a
 * superuser login with [password] on [port] and reports superuser privileges,
 * e.g. `vm.ip should acceptSuperuserLogin(5432, "secret")`. [user] defaults to
 * the role's default superuser name (`rds`). TLS is disabled unless
 * [sslProperties] are given (e.g. `sslmode`, `sslrootcert`, `sslcert`, `sslkey`).
 */
fun acceptSuperuserLogin(
    port: Int,
    password: String,
    user: String = "rds",
    database: String = "postgres",
    timeout: Duration = 5.seconds,
    sslProperties: Map<String, String> = emptyMap(),
): Matcher<String> =
    Matcher { host ->
        val url = "jdbc:postgresql://$host:$port/$database"
        val properties =
            Properties().apply {
                setProperty("user", user)
                setProperty("password", password)
                setProperty("sslmode", "disable")
                setProperty("connectTimeout", timeout.inWholeSeconds.toString())
                setProperty("loginTimeout", timeout.inWholeSeconds.toString())
                sslProperties.forEach { (key, value) -> setProperty(key, value) }
            }

        val (passed, detail) =
            try {
                DriverManager.getConnection(url, properties).use { connection ->
                    connection.createStatement().use { statement ->
                        statement.executeQuery("SELECT current_setting('is_superuser')").use { rs ->
                            rs.next()
                            val isSuperuser = rs.getString(1)
                            (isSuperuser == "on") to "connected, is_superuser=$isSuperuser"
                        }
                    }
                }
            } catch (e: SQLException) {
                false to (e.message ?: e.toString())
            }

        MatcherResult(
            passed,
            { "expected $user to log in as superuser at $url but: $detail" },
            { "expected $user not to log in as superuser at $url" },
        )
    }

/**
 * Kotest matcher asserting the connected PostgreSQL server reports major version
 * [major] (via `server_version_num`), e.g. `connection should haveServerMajorVersion(18)`.
 */
fun haveServerMajorVersion(major: Int): Matcher<PostgresConnection> =
    Matcher { connection ->
        val (actual, error) =
            try {
                connection.open().use { c ->
                    c.createStatement().use { statement ->
                        statement.executeQuery("SELECT current_setting('server_version_num')::int").use { rs ->
                            rs.next()
                            (rs.getInt(1) / 10000) to null
                        }
                    }
                }
            } catch (e: SQLException) {
                -1 to (e.message ?: e.toString())
            }
        MatcherResult(
            error == null && actual == major,
            { "expected PostgreSQL major version $major but ${error?.let { "failed: $it" } ?: "found $actual"}" },
            { "expected PostgreSQL major version not to be $major" },
        )
    }

/** Asserts the connected PostgreSQL server reports major version [major]; returns the receiver for chaining. */
infix fun PostgresConnection.shouldHaveServerMajorVersion(major: Int): PostgresConnection {
    this should haveServerMajorVersion(major)
    return this
}
