package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VectorServiceRoleTest {
    private fun role(
        units: List<String> = listOf("abc123.service"),
        dataDir: String = "/storage/local/data/tenants/tenant1/environments/env1/services/abc123/vector",
        structuredLogging: Boolean = false,
    ) = VectorServiceRole(
        units = units,
        tenantResourceId = TenantResourceId("tenant1"),
        environmentResourceId = EnvironmentResourceId("env1"),
        serviceResourceId = ServiceResourceId("abc123"),
        deploymentResourceId = DeploymentResourceId("dep1"),
        serverResourceId = ServerResourceId("srv1"),
        victoriaLogsUrl = "http://logs:9428",
        victoriaLogsToken = "the-token",
        dataDir = dataDir,
        structuredLogging = structuredLogging,
    )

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
    fun `refuses no units and a unit that is not a service`() {
        shouldThrow<IllegalArgumentException> { role(emptyList()) }
        shouldThrow<IllegalArgumentException> { role(listOf("abc123")) }
    }
}
