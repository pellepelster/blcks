package de.solidblocks.cloud.ansible.roles

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PostgresExporterRoleTest {
    @Test
    fun `passes the connection string and the port it answers on`() {
        val role = PostgresExporterRole("postgresql://rds:secret@localhost:5432/postgres?sslmode=disable")

        role.name shouldBe "blcks.cloud.postgres_exporter"
        role.vars shouldContain ("postgres_exporter_dsn" to "postgresql://rds:secret@localhost:5432/postgres?sslmode=disable")
        role.vars shouldContain ("postgres_exporter_port" to "9187")
    }

    /** What a shipper on the same machine is pointed at; the exporter sends nothing itself. */
    @Test
    fun `says where its metrics are read from`() {
        PostgresExporterRole("postgresql://x", port = 9188).metricsUrl shouldBe "http://localhost:9188/metrics"
    }

    @Test
    fun `refuses an instance it could not reach`() {
        shouldThrow<IllegalArgumentException> { PostgresExporterRole("") }
        shouldThrow<IllegalArgumentException> { PostgresExporterRole("postgresql://x", port = 0) }
    }
}
