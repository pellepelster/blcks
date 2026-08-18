package de.solidblocks.cloud.ansible.kotest

import io.kotest.matchers.Matcher
import io.kotest.matchers.MatcherResult
import java.sql.SQLException

fun PostgresConnection.createDogsTable() {
    open().use { connection ->
        connection.createStatement().use { statement ->
            statement.execute("CREATE TABLE IF NOT EXISTS dogs (id SERIAL PRIMARY KEY, name TEXT NOT NULL)")
        }
    }
}

fun PostgresConnection.insertDog(name: String) {
    open().use { connection ->
        connection.prepareStatement("INSERT INTO dogs (name) VALUES (?)").use { statement ->
            statement.setString(1, name)
            statement.executeUpdate()
        }
    }
}

fun containDog(name: String): Matcher<PostgresConnection> =
    Matcher { connection ->
        val (found, error) =
            try {
                connection.open().use { c ->
                    c.prepareStatement("SELECT count(*) FROM dogs WHERE name = ?").use { statement ->
                        statement.setString(1, name)
                        statement.executeQuery().use { rs ->
                            rs.next()
                            (rs.getInt(1) > 0) to null
                        }
                    }
                }
            } catch (e: SQLException) {
                false to (e.message ?: e.toString())
            }
        MatcherResult(
            found,
            { "expected dogs to contain a dog named '$name'${error?.let { " but: $it" } ?: ""}" },
            { "expected dogs not to contain a dog named '$name'" },
        )
    }

fun haveDogCount(expected: Int): Matcher<PostgresConnection> =
    Matcher { connection ->
        val (actual, error) =
            try {
                connection.open().use { c ->
                    c.createStatement().use { statement ->
                        statement.executeQuery("SELECT count(*) FROM dogs").use { rs ->
                            rs.next()
                            rs.getInt(1) to null
                        }
                    }
                }
            } catch (e: SQLException) {
                -1 to (e.message ?: e.toString())
            }
        MatcherResult(
            error == null && actual == expected,
            { "expected dogs to contain $expected row(s) but ${error?.let { "failed: $it" } ?: "found $actual"}" },
            { "expected dogs not to contain $expected row(s)" },
        )
    }
