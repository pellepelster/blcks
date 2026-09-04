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

/*
 * What a rollout has to have left behind, whatever the service type: its records in the log store,
 * its readings in the metric store, and no failure in the activity log.
 *
 * Written against the clients rather than as methods on a test base, because which store a test
 * reads is a property of where it deployed - the libvirt tests read the local stack, the hetzner
 * one reads the dev stack through a tunnel - while what is asserted about the answer is the same
 * everywhere. What differs per type is passed in: the unit the records come from, and the series
 * the type's own exporter writes.
 */

/** How many trees the activity log is read in at a time; the log of one rollout is short. */
private const val ACTIVITY_LOG_PAGE_SIZE = 100

/**
 * Nothing the rollout did was recorded as a failure.
 *
 * The whole path writes to the activity log as it goes - the environment's apply that makes the
 * bucket, the server's that boots the machine, the deployment's that runs the roles - and it
 * writes an error line for a step that raised, whether or not a later attempt got through. What a
 * test asserts otherwise is the end state, and a diff that runs on a timer reaches the same end
 * state after a step failed once; the log is what tells the two apart.
 *
 * Read as the tenant, so what is asserted is what a tenant is shown. A test that induces a failure
 * on purpose - destroying a machine, say - calls this before it does, not after.
 */
fun ApiClient.verifyNoActivityLogErrors() {
    val entries = activityLog()

    // A rollout writes to the log the whole way through, so an empty one is a read that found
    // nothing rather than a run that recorded nothing - and the filter below would be satisfied
    // by either.
    entries.shouldNotBeEmpty()

    // rendered before the assertion, so a failure names the lines rather than printing what kotest
    // makes of a JsonNode
    entries
        .filter { it["severity"].asText() == ActivityLogSeverity.error.name }
        .map { "${it["timestamp"].asText()} ${it["line"].asText()}" }
        .shouldBeEmpty()
}

/**
 * Every line of the tenant's log, sub-entries included, over as many pages as it takes.
 *
 * `total` counts root entries and a page holds that many trees, so the paging is over roots while
 * what comes back - and what is asserted on - is every entry under them.
 */
private fun ApiClient.activityLog(): List<JsonNode> {
    val entries = mutableListOf<JsonNode>()
    var page = 0

    while (true) {
        val response = get("/api/v1/activity-log?page=$page&pageSize=$ACTIVITY_LOG_PAGE_SIZE").successful().json()
        entries += response["entries"].toList()

        if ((page + 1).toLong() * ACTIVITY_LOG_PAGE_SIZE >= response["total"].asLong()) {
            return entries
        }

        page++
    }
}

/**
 * The shipper on the machine reached the log store: the service logged to the journal of [unit],
 * the shipper wrote the records over the bridge with the token the controller minted for this
 * machine, and vmauth filed them under the tenant that token names - not the root tenant the
 * platform's own writers use, and not one the machine could have asked for.
 *
 * [matching] picks the record to assert on, for a type that has one line worth waiting for - a
 * cluster saying it is up, say. The default takes the first record there is, which is the claim
 * that anything at all was shipped. [alsoContains] is what that record has to hold beyond the ids
 * every record carries.
 */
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

    // the deployment log view reads this tenant and no other, so a record in root is a record the
    // view never shows
    query("service_resource_id:\"$serviceResourceId\"", LogsTenant.ROOT).shouldBeEmpty()

    val shipped = records()
    shipped.shouldNotBeEmpty()

    // asserted on one record rather than on all of them joined: every record carries the whole
    // label set, so a set that is only complete across records is one that is not on any of them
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

/**
 * The same machine's host readings reached the metric store: how hot, how full, how much memory is
 * left. Every type has these, because the shipper takes them from the machine rather than from
 * what runs on it, and the shared host charts are drawn from them.
 *
 * The tenant label is the point. The machine sets it itself, but vmauth replaces it with the one
 * the token names before the store ever sees it - so a series carrying this deployment's tenant is
 * a series the store filed there, not one a machine claimed.
 */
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

/**
 * The readings of what runs on the machine, which are the type's own: [series] is what its charts
 * ask for. They take longer to arrive than the host's - the exporter has to be up, and the shipper
 * has to have scraped it at least once - so the first of them is waited for.
 *
 * A reading carries what it is of, which is what scopes a chart to one deployment.
 */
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

/**
 * The values of [label] across the series of [name] this server wrote - what a chart draws a line
 * each for, and what says the readings are per database or per filesystem rather than one number
 * for the machine.
 */
fun MetricsStoreClient.labelValues(
    name: String,
    server: BaseServerEntity,
    label: String,
): List<String> = query("$name${byServer(server)}").mapNotNull { it[label] }

private fun byServer(server: BaseServerEntity) = """{server_resource_id="${server.resourceId.id}"}"""
