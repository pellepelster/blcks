package de.solidblocks.cloud.controller.testsupport

import com.fasterxml.jackson.databind.JsonNode
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.victorialogs.LogsTenant
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds

private const val ACTIVITY_LOG_PAGE_SIZE = 100

fun ApiClient.verifyNoActivityLogErrors() {
    val entries = activityLog()

    entries.shouldNotBeEmpty()

    val errors = entries.filter { it["severity"].asText() == ActivityLogSeverity.error.name }

    errors
        .filterNot { recoveredHealthLoss(it, entries) }
        .map { "${it["timestamp"].asText()} ${it["line"].asText()}" }
        .shouldBeEmpty()
}

private fun recoveredHealthLoss(
    entry: JsonNode,
    entries: List<JsonNode>,
): Boolean {
    val entity = HEALTH_LOST.find(entry["line"].asText())?.groupValues?.get(1) ?: return false

    return entries.any {
        HEALTH_REGAINED.find(it["line"].asText())?.groupValues?.get(1) == entity &&
            it["timestamp"].asText() > entry["timestamp"].asText()
    }
}

private val HEALTH_LOST = Regex("""^(.+) health changed from \w+ to unhealthy$""")
private val HEALTH_REGAINED = Regex("""^(.+) health changed from \w+ to healthy$""")

private fun ApiClient.activityLog(): List<JsonNode> {
    val entries = mutableListOf<JsonNode>()
    var page = 0

    while (true) {
        val response = get("/api/v1/activity-log?page=$page&pageSize=$ACTIVITY_LOG_PAGE_SIZE").successful().json()
        entries += response["items"].toList()

        if ((page + 1).toLong() * ACTIVITY_LOG_PAGE_SIZE >= response["total"].asLong()) {
            return entries
        }

        page++
    }
}

fun LogStoreClient.verifyLogsShipped(
    deployment: DeploymentEntity,
    server: BaseServerEntity,
    unit: String,
    matching: (String) -> Boolean = { true },
    alsoContains: List<String> = emptyList(),
) {
    val serviceResourceId = deployment.service.resourceId
    val tenant = LogsTenant(deployment.service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)
    val records = { query("service_resource_id:\"$serviceResourceId\"", tenant) }

    await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
        records().any(matching)
    }

    query("service_resource_id:\"$serviceResourceId\"", LogsTenant.ROOT).shouldBeEmpty()

    val shipped = records()
    shipped.shouldNotBeEmpty()

    withClue(shipped.joinToString("\n")) {
        val record = shipped.first(matching)
        record shouldContain "\"unit\":\"$unit\""
        record shouldContain "\"deployment_resource_id\":\"${deployment.resourceId.id}\""
        record shouldContain "\"server_resource_id\":\"${server.resourceId.id}\""
        record shouldContain "\"environment_resource_id\":\"${deployment.environment.resourceId.id}\""
        record shouldContain "\"tenant_resource_id\":\"${deployment.service.resourceGroup.tenant.resourceId.id}\""
        alsoContains.forEach { record shouldContain it }
    }
}

fun MetricsStoreClient.verifyHostMetricsShipped(
    deployment: DeploymentEntity,
    server: BaseServerEntity,
) {
    val byServer = byServer(server)

    await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
        query("host_memory_available_bytes$byServer").isNotEmpty()
    }

    listOf("host_cpu_seconds_total", "host_memory_available_bytes", "host_filesystem_free_bytes").forEach {
        withClue(it) { query("$it$byServer").shouldNotBeEmpty() }
    }

    val series = query("host_memory_available_bytes$byServer").first()
    series["tenant_resource_id"] shouldBe deployment.service.resourceGroup.tenant.resourceId.id
    series["service_resource_id"] shouldBe deployment.service.resourceId.id
    series["deployment_resource_id"] shouldBe deployment.resourceId.id
}

fun MetricsStoreClient.verifyServiceMetricsShipped(
    deployment: DeploymentEntity,
    server: BaseServerEntity,
    series: List<String>,
) {
    val byServer = byServer(server)

    await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
        query("${series.first()}$byServer").isNotEmpty()
    }

    series.forEach { withClue(it) { query("$it$byServer").shouldNotBeEmpty() } }

    val first = query("${series.first()}$byServer").first()
    first["tenant_resource_id"] shouldBe deployment.service.resourceGroup.tenant.resourceId.id
    first["service_resource_id"] shouldBe deployment.service.resourceId.id
    first["deployment_resource_id"] shouldBe deployment.resourceId.id
}

fun MetricsStoreClient.labelValues(
    name: String,
    server: BaseServerEntity,
    label: String,
): List<String> = query("$name${byServer(server)}").mapNotNull { it[label] }

private fun byServer(server: BaseServerEntity) = """{server_resource_id="${server.resourceId.id}"}"""
