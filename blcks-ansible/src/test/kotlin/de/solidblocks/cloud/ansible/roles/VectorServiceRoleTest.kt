package de.solidblocks.cloud.ansible.roles

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VectorServiceRoleTest {
    private fun role(units: List<String> = listOf("abc123.service")) =
        VectorServiceRole(
            units = units,
            tenantResourceId = "tenant1",
            environmentResourceId = "env1",
            serviceResourceId = "abc123",
            deploymentResourceId = "dep1",
            serverResourceId = "srv1",
            victoriaLogsUrl = "http://logs:9428",
            victoriaLogsUser = "ingestion",
            victoriaLogsPassword = "secret",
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
        vars shouldContain ("vector_service_victorialogs_password" to "secret")
        role().name shouldBe "blcks.cloud.vector_service"
    }

    @Test
    fun `refuses no units and a unit that is not a service`() {
        shouldThrow<IllegalArgumentException> { role(emptyList()) }
        shouldThrow<IllegalArgumentException> { role(listOf("abc123")) }
    }
}
