package de.solidblocks.cloud.codegen

import liquibase.Contexts
import liquibase.LabelExpression
import liquibase.Liquibase
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import liquibase.resource.ClassLoaderResourceAccessor
import java.sql.Connection

/**
 * Testcontainers `TC_INITFUNCTION` hook: applies the Liquibase changelog to the
 * throwaway Postgres that backs jOOQ code generation, so jOOQ reads the real
 * schema. Must not close the connection — Testcontainers keeps using it.
 */
object JooqInit {
    @JvmStatic
    fun initialize(connection: Connection) {
        val database =
            DatabaseFactory
                .getInstance()
                .findCorrectDatabaseImplementation(JdbcConnection(connection))
        Liquibase(
            "db/changelog/db.changelog-master.yaml",
            ClassLoaderResourceAccessor(),
            database,
        ).update(Contexts(), LabelExpression())
    }
}
