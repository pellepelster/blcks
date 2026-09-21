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
 * What a deployment has to leave behind, whatever the service type: records in the log store,
 * readings in the metric store, and no failure in the activity log.
 *
 * Written against the clients rather than a test base, because which store a test reads depends on
 * where it deployed while the assertions are the same everywhere. What differs per type is passed
 * in: the unit the records come from, and the series the type's exporter writes.
 */

/** How many trees the activity log is read in at a time; one deployment's log is short. */
private const val ACTIVITY_LOG_PAGE_SIZE = 100

/**
 * Nothing the deployment did was recorded as a failure.
 *
 * Every apply on the way writes to the activity log, including an error line for a step that
 * raised, whether or not a later attempt got through. Other assertions read the end state, which a
 * timed diff reaches even after a step failed once; the log tells the two apart.
 *
 * A health check that failed and then passed again is not one of those failures - see
 * [recoveredHealthLoss]. Read as the tenant, so it asserts what a tenant is shown. A test that
 * induces a failure on purpose calls this before it does so.
 */
fun ApiClient.verifyNoActivityLogErrors() {
    val entries = activityLog()

    // A deployment writes to the log throughout, so an empty log is a read that found nothing.
    // The filter below would be satisfied by either.
    entries.shouldNotBeEmpty()

    val errors = entries.filter { it["severity"].asText() == ActivityLogSeverity.error.name }

    // rendered before the assertion, so a failure names the lines
    errors
        .filterNot { recoveredHealthLoss(it, entries) }
        .map { "${it["timestamp"].asText()} ${it["line"].asText()}" }
        .shouldBeEmpty()
}

/**
 * Whether [entry] is an entity being unhealthy and becoming healthy after it.
 *
 * Two of those happen in every rollout. A machine is not answering yet when the first check of it
 * runs, which reads as unknown becoming unhealthy; and a machine is busy while its own roles are
 * applied - a package upgrade, a service restart - so a check that lands in that window reads as
 * healthy becoming unhealthy. Both are recorded at the severity of an error, because a tenant is
 * meant to see them.
 *
 * The health the rollout ends in is what a test asserts elsewhere, so a loss that was made good
 * again says nothing about the rollout, while one that stands does.
 *
 * Paired by the entity the line names and by time: the return has to come after the loss.
 */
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

/**
 * What the platform writes when an entity is not answering its health check, and when it answers.
 *
 * The entity is whatever stands in front of the phrase, because `Entity.logText` is not one shape:
 * a server names itself `server 'web-1'` and a deployment `deployment of service 'db-1' in
 * environment 'default'`. A pattern anchored on one shape alone would miss the other, so a loss
 * of a deployment that was made good again would read as a failure. Anchored, so the capture is
 * the whole name.
 */
private val HEALTH_LOST = Regex("""^(.+) health changed from \w+ to unhealthy$""")
private val HEALTH_REGAINED = Regex("""^(.+) health changed from \w+ to healthy$""")

/**
 * Every line of the tenant's log, sub-entries included, over as many pages as it takes. `total`
 * counts root entries, so the paging is over roots while what comes back is every entry under them.
 */
private fun ApiClient.activityLog(): List<JsonNode> {
    val entries = mutableListOf<JsonNode>()
    var page = 0

    while (true) {
        val response = get("/api/v1/activity-log?page=$page&pageSize=$ACTIVITY_LOG_PAGE_SIZE").successful().json()
        // the shared envelope of every paginated endpoint names its page "items"
        entries += response["items"].toList()

        if ((page + 1).toLong() * ACTIVITY_LOG_PAGE_SIZE >= response["total"].asLong()) {
            return entries
        }

        page++
    }
}

/**
 * The shipper on the server reached the log store: the service logged to the journal of [unit], the
 * shipper wrote the records with the token the controller minted, and vmauth filed them under the
 * tenant that token names rather than the root tenant or one the server asked for.
 *
 * [matching] picks the record to assert on, for a type with one line worth waiting for; the default
 * takes the first record. [alsoContains] is what that record holds beyond the ids every record has.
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

    // the deployment log view reads this tenant only, so a record in root is never shown
    query("service_resource_id:\"$serviceResourceId\"", LogsTenant.ROOT).shouldBeEmpty()

    val shipped = records()
    shipped.shouldNotBeEmpty()

    // one record, not all of them joined: every record carries the whole label set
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
 * The same server's host readings reached the metric store: how hot, how full, how much memory is
 * left. Every type has these, because the shipper takes them from the server rather than from what
 * runs on it, and the shared host charts are drawn from them.
 *
 * The tenant label is the point: the server sets it, but vmauth replaces it with the one the token
 * names, so a series under this tenant is one the store filed there.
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
 * The readings of what runs on the server, which are the type's own: [series] is what its charts
 * ask for. They arrive later than the host's, because the exporter has to be up and scraped once,
 * so the first is waited for. A reading carries what it is of, which scopes a chart to one
 * deployment.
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
 * The values of [label] across the series of [name] this server wrote: what a chart draws a line
 * each for, and what makes the readings per database or per filesystem.
 */
fun MetricsStoreClient.labelValues(
    name: String,
    server: BaseServerEntity,
    label: String,
): List<String> = query("$name${byServer(server)}").mapNotNull { it[label] }

private fun byServer(server: BaseServerEntity) = """{server_resource_id="${server.resourceId.id}"}"""
