package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class VectorServiceRoleTest {
    private fun role(
        units: List<String> = listOf("abc123.service"),
        dataDir: String = "/storage/local/data/tenants/tenant1/environments/env1/services/abc123/vector",
        structuredLogging: Boolean = false,
        logFiles: List<String> = emptyList(),
        logFilesFormat: VectorFileFormat = VectorFileFormat.text,
        logFilesGroup: String? = null,
        logFilesUnit: String? = null,
        victoriaMetricsUrl: String? = null,
        metricsIntervalSeconds: Int = 30,
        scrapeEndpoints: List<String> = emptyList(),
        victoriaLogsToken: String = "the-token",
    ) = VectorServiceRole(
        units = units,
        tenantResourceId = TenantResourceId("tenant1"),
        environmentResourceId = EnvironmentResourceId("env1"),
        serviceResourceId = ServiceResourceId("abc123"),
        deploymentResourceId = DeploymentResourceId("dep1"),
        serverResourceId = ServerResourceId("srv1"),
        victoriaLogsUrl = "http://logs:9428",
        victoriaLogsToken = victoriaLogsToken,
        dataDir = dataDir,
        structuredLogging = structuredLogging,
        logFiles = logFiles,
        logFilesFormat = logFilesFormat,
        logFilesGroup = logFilesGroup,
        logFilesUnit = logFilesUnit,
        victoriaMetricsUrl = victoriaMetricsUrl,
        metricsIntervalSeconds = metricsIntervalSeconds,
        scrapeEndpoints = scrapeEndpoints,
    )

    /**
     * The token is signed with a random nonce and carries the minute it was issued, so it is a
     * new string every time the role is built for the same machine. In the fingerprint that would
     * differ on every diff and the roles would be applied again forever.
     */
    @Test
    fun `a freshly minted token does not change what the role fingerprints as`() {
        RoleMarkers.of(listOf(role())) shouldBe
            RoleMarkers.of(listOf(role(victoriaLogsToken = "a-token-minted-a-second-later")))
    }

    @Test
    fun `what the token is for is stated beside it, so a real change is still seen`() {
        RoleMarkers.of(listOf(role())) shouldNotBe
            RoleMarkers.of(listOf(role(units = listOf("other.service"))))
    }

    @Test
    fun `passes the units as json and the ids as they are`() {
        val vars = role(listOf("abc123.service", "abc123-worker.service")).vars

        vars shouldContain ("vector_service_units" to """["abc123.service","abc123-worker.service"]""")
        vars shouldContain ("vector_service_tenant_resource_id" to "tenant1")
        vars shouldContain ("vector_service_environment_resource_id" to "env1")
        vars shouldContain ("vector_service_service_resource_id" to "abc123")
        vars shouldContain ("vector_service_deployment_resource_id" to "dep1")
        vars shouldContain ("vector_service_server_resource_id" to "srv1")
        vars shouldContain ("vector_service_victorialogs_url" to "http://logs:9428")
        vars shouldContain ("vector_service_victorialogs_token" to "the-token")
        role().name shouldBe "blcks.cloud.vector_service"
    }

    @Test
    fun `takes the data directory finished rather than joining the ids itself`() {
        role().vars shouldContain
            (
                "vector_service_data_dir" to
                    "/storage/local/data/tenants/tenant1/environments/env1/services/abc123/vector"
            )

        // the ids are here to label log records with, not to build a path out of
        shouldThrow<IllegalArgumentException> { role(dataDir = "var/lib/vector") }
    }

    @Test
    fun `states the logging switch either way, so turning it off reaches the machine`() {
        role().vars shouldContain ("vector_service_structured_logging" to "false")
        role(structuredLogging = true).vars shouldContain ("vector_service_structured_logging" to "true")
    }

    @Test
    fun `ships no files unless it is given some`() {
        val vars = role().vars

        vars shouldContain ("vector_service_log_files" to "[]")
        vars shouldContain ("vector_service_log_files_format" to "text")
        vars shouldContain ("vector_service_log_files_group" to "")
        vars shouldContain ("vector_service_log_files_unit" to "")
    }

    @Test
    fun `passes the shipped files, how they are written and who may read them`() {
        val vars =
            role(
                logFiles = listOf("/storage/volume/data/db/logs/*.json"),
                logFilesFormat = VectorFileFormat.postgres_json,
                logFilesGroup = "postgres",
                logFilesUnit = "postgresql@17-abc123.service",
            ).vars

        vars shouldContain ("vector_service_log_files" to """["/storage/volume/data/db/logs/*.json"]""")
        vars shouldContain ("vector_service_log_files_format" to "postgres_json")
        vars shouldContain ("vector_service_log_files_group" to "postgres")
        vars shouldContain ("vector_service_log_files_unit" to "postgresql@17-abc123.service")
    }

    @Test
    fun `refuses a file pattern that is not absolute`() {
        // a relative pattern resolves against whatever directory the shipper was started in
        shouldThrow<IllegalArgumentException> { role(logFiles = listOf("logs/*.json")) }
    }

    @Test
    fun `refuses a file format when no file is shipped`() {
        shouldThrow<IllegalArgumentException> { role(logFilesFormat = VectorFileFormat.postgres_json) }
    }

    @Test
    fun `refuses no units and a unit that is not a service`() {
        shouldThrow<IllegalArgumentException> { role(emptyList()) }
        shouldThrow<IllegalArgumentException> { role(listOf("abc123")) }
    }

    /** Stated either way, so a machine that shipped metrics and no longer should stops. */
    @Test
    fun `metrics are shipped only when a store was named`() {
        role().vars shouldContain ("vector_service_metrics_url" to "")
        role(victoriaMetricsUrl = "http://metrics:9428").vars shouldContain
            ("vector_service_metrics_url" to "http://metrics:9428")
        role().vars shouldContain ("vector_service_metrics_interval_seconds" to "30")
    }

    @Test
    fun `an interval that samples nothing is refused`() {
        shouldThrow<IllegalArgumentException> { role(metricsIntervalSeconds = 0) }
    }

    @Test
    fun `scraped endpoints cross as json, empty when there are none`() {
        role().vars shouldContain ("vector_service_scrape_endpoints" to "[]")
        role(
            victoriaMetricsUrl = "http://metrics:9428",
            scrapeEndpoints = listOf("http://localhost:9187/metrics"),
        ).vars shouldContain ("vector_service_scrape_endpoints" to """["http://localhost:9187/metrics"]""")
    }

    /** A scrape with nowhere to ship what it reads is work for nothing. */
    @Test
    fun `scraping without a metric store is refused`() {
        shouldThrow<IllegalArgumentException> { role(scrapeEndpoints = listOf("http://localhost:9187/metrics")) }
    }
}
