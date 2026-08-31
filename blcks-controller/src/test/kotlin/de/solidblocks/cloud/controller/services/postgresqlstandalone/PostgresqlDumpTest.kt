package de.solidblocks.cloud.controller.services.postgresqlstandalone

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldEndWith
import org.junit.jupiter.api.Test

/**
 * What the export runs on a machine. The commands are built here rather than on the machine, so
 * this is where it is decided what a dump contains and what a database may be called.
 */
class PostgresqlDumpTest {
    @Test
    fun `dumpCommand runs the binaries of the cluster's own major version`() {
        PostgresqlDump.dumpCommand(17, "orders") shouldContain "/usr/lib/postgresql/17/bin/pg_dump "
        PostgresqlDump.dumpCommand(16, "orders") shouldContain "/usr/lib/postgresql/16/bin/pg_dump "
    }

    @Test
    fun `dumpCommand reaches the cluster over the unix socket as the postgres user`() {
        val command = PostgresqlDump.dumpCommand(18, "orders")

        command shouldContain "sudo -n -u postgres"
        command shouldContain "--host=/var/run/postgresql"
        command shouldContain "--port=${PostgresqlStandaloneService.PORT}"
        // peer authentication answers for it, and a prompt would hang until the timeout
        command shouldContain "--no-password"
    }

    @Test
    fun `dumpCommand asks for an archive a later major version can restore`() {
        val command = PostgresqlDump.dumpCommand(18, "orders")

        command shouldContain "--format=custom"
        command shouldContain "--compress=6"
        command shouldContain "--create"
        command shouldContain "--quote-all-identifiers"
        command shouldEndWith "'orders'"
    }

    @Test
    fun `globalsCommand takes the roles without their passwords`() {
        val command = PostgresqlDump.globalsCommand(18)

        command shouldContain "/usr/lib/postgresql/18/bin/pg_dumpall"
        command shouldContain "--globals-only"
        command shouldContain "--no-role-passwords"
    }

    @Test
    fun `exportableName accepts a name this service could have created`() {
        PostgresqlDump.exportableName("orders") shouldBe "orders"
        PostgresqlDump.exportableName("orders_2024") shouldBe "orders_2024"
        PostgresqlDump.exportableName("orders-eu") shouldBe "orders-eu"
    }

    @Test
    fun `exportableName rejects a name a shell would read as more than a name`() {
        listOf(
            "orders; rm -rf /",
            "orders'",
            "orders \$(id)",
            "orders`id`",
            "orders|id",
            "orders one",
            "orders\nmore",
            "Orders",
            "1orders",
            "",
            "o".repeat(64),
        ).forEach { name ->
            shouldThrow<IllegalArgumentException> { PostgresqlDump.exportableName(name) }
        }
    }

    @Test
    fun `dumpCommand refuses to name a database this service could not have created`() {
        shouldThrow<IllegalArgumentException> { PostgresqlDump.dumpCommand(18, "orders; rm -rf /") }
    }

    @Test
    fun `the databases query leaves out what holds nothing of the tenant's`() {
        PostgresqlDump.DATABASES_QUERY shouldContain "not datistemplate"
        PostgresqlDump.DATABASES_QUERY shouldContain "datallowconn"
        PostgresqlDump.DATABASES_QUERY shouldContain "datname <> 'postgres'"
    }
}
