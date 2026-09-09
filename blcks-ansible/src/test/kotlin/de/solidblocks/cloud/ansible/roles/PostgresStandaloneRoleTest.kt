package de.solidblocks.cloud.ansible.roles

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PostgresStandaloneRoleTest {
    private fun role(
        id: String = "abc123",
        baseDataDir: String = "/storage/volume/data/tenants/t1/environments/e1/services/abc123/postgresql",
        version: Int = 17,
        trackIoTiming: Boolean = true,
    ) = PostgresStandaloneRole(
        id = id,
        baseDataDir = baseDataDir,
        password = "secret",
        version = version,
        trackIoTiming = trackIoTiming,
    )

    @Test
    fun `the data directory is the base directory, the instance and the version`() {
        // what the role itself joins; a cluster restores only into its own major version, and
        // two instances must not share a directory
        role().dataDir shouldBe "/storage/volume/data/tenants/t1/environments/e1/services/abc123/postgresql/abc123/17"
    }

    /**
     * Beside the data directory, never below it: initdb creates that one as 0700, so a log below
     * it could not be read by anything but postgres - and the shipper is not postgres.
     */
    @Test
    fun `the log directory is beside the data directory, not inside it`() {
        role().logDir shouldBe "/storage/volume/data/tenants/t1/environments/e1/services/abc123/postgresql/abc123/logs"
        role().vars shouldContain ("postgres_standalone_log_dir" to role().logDir)
        role().logDir.startsWith("${role().dataDir}/") shouldBe false
    }

    /** The mount check is opt-in, and a mount the data directory does not lie on is a mistake. */
    @Test
    fun `the data mount reaches the role only when given, and must hold the data directory`() {
        role().vars.keys shouldNotContain "postgres_standalone_data_mount"

        val checked =
            PostgresStandaloneRole(id = "abc123", baseDataDir = "/storage/volume/data/pg", password = "s", dataMount = "/storage/volume")
        checked.vars shouldContain ("postgres_standalone_data_mount" to "/storage/volume")

        shouldThrow<IllegalArgumentException> {
            PostgresStandaloneRole(id = "abc123", baseDataDir = "/storage/local/data/pg", password = "s", dataMount = "/storage/volume")
        }
        shouldThrow<IllegalArgumentException> {
            PostgresStandaloneRole(id = "abc123", baseDataDir = "/storage/volume/data/pg", password = "s", dataMount = "storage/volume")
        }
    }

    @Test
    fun `the version reaches the role as the version the caller chose`() {
        role(version = 16).vars shouldContain ("postgres_standalone_version" to "16")
        // the log is the instance's, not the version's: a version cannot change under a cluster
        role(version = 16).logDir shouldBe role(version = 17).logDir
    }

    @Test
    fun `a client ca without a server certificate is refused`() {
        shouldThrow<IllegalArgumentException> {
            PostgresStandaloneRole("abc123", "/data", "secret", clientCaCertificate = "-----BEGIN CERTIFICATE-----")
        }
    }

    /** Stated either way, so turning the timing off reaches the instance's configuration. */
    @Test
    fun `states whether the instance times its block reads`() {
        role().vars shouldContain ("postgres_standalone_track_io_timing" to "true")
        role(trackIoTiming = false).vars shouldContain ("postgres_standalone_track_io_timing" to "false")
    }

    /**
     * The role builds the exporter's connection string from the superuser and the port it already
     * holds, so nothing here restates the instance's credential.
     */
    @Test
    fun `runs an exporter only when a port is given`() {
        role().vars.keys shouldNotContain "postgres_standalone_exporter_enabled"
        role().metricsUrl shouldBe null

        val exported = PostgresStandaloneRole("abc123", "/data", "secret", exporterPort = 9187)
        exported.vars shouldContain ("postgres_standalone_exporter_enabled" to "true")
        exported.vars shouldContain ("postgres_standalone_exporter_port" to "9187")
    }

    /** What a shipper on the same machine is pointed at; the exporter sends nothing itself. */
    @Test
    fun `says where its metrics are read from`() {
        PostgresStandaloneRole("abc123", "/data", "secret", exporterPort = 9188).metricsUrl shouldBe
            "http://localhost:9188/metrics"
    }

    @Test
    fun `refuses an exporter port that is not a port`() {
        shouldThrow<IllegalArgumentException> { PostgresStandaloneRole("abc123", "/data", "secret", exporterPort = 0) }
    }
}
