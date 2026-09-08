package de.solidblocks.cloud.backend.deployment

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.victorialogs.LogRecord
import de.solidblocks.victorialogs.LogsTenant
import de.solidblocks.victorialogs.VictoriaLogsManager
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

data class DeploymentLogLine(
    val time: Instant,
    val message: String,
    /** Best effort, from wherever the writer left one; null when nothing said. */
    val level: LogLevel?,
    val server: String?,
    /** The configuration version of the record's deployment; null when that deployment is gone. */
    val version: Int?,
)

data class DeploymentLogPage(
    val lines: List<DeploymentLogLine>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
    val windowStart: Instant,
    val windowEnd: Instant,
)

/**
 * Reads the journal a deployment's server shipped to the log store: the records the vector_service
 * role labelled with this deployment, filed under the tenant and environment the server's token
 * names - the pair [JavaSpringService] mints it for - never the root tenant the platform's own
 * writers use.
 *
 * A page is read newest first out of a window that ends at [page]'s `until`. The caller freezes
 * that end on its first page and hands it back, so the offsets stay put while new records arrive.
 * [since] is the live counterpart.
 *
 * `deploymentOnly` narrows a read to one deployment. Turned off, the stream key is left - one
 * service in one environment - so the log reads across the deployments the service went through.
 */
@Component
class DeploymentLogsService(
    private val victoriaLogsManager: VictoriaLogsManager,
    private val deploymentService: DeploymentService,
) {
    private val mapper = ObjectMapper()

    /**
     * The configuration version of each deployment, filled as records name one. A page of a
     * hundred records names a handful of deployments, so it hits far more often than it misses.
     *
     * No expiry is needed, because a deployment's version never moves. A bound is: past
     * [MAX_CACHED_VERSIONS] the map is dropped whole and filled again.
     */
    private val versions = ConcurrentHashMap<DeploymentResourceId, Int>()

    fun page(
        deployment: DeploymentEntity,
        page: Int,
        pageSize: Int,
        search: String?,
        until: Instant?,
        deploymentOnly: Boolean = true,
        now: Instant = Instant.now(),
    ): DeploymentLogPage {
        require(page >= 0) { "page must not be negative" }
        require(pageSize in 1..MAX_PAGE_SIZE) { "page size must be between 1 and $MAX_PAGE_SIZE" }

        val end = until ?: now
        val start = end.minus(WINDOW)
        val filter = filter(deployment, search, deploymentOnly)
        val tenant = tenant(deployment)

        val lines =
            victoriaLogsManager
                .query("$filter | sort by (_time) desc", start, end, pageSize, page * pageSize, tenant)
                .toLines(deployment)
        val total =
            victoriaLogsManager
                .query("$filter | stats count() as $COUNT_FIELD", start, end, null, null, tenant)
                .firstOrNull()
                ?.fields
                ?.get(COUNT_FIELD)
                ?.toLongOrNull() ?: 0

        return DeploymentLogPage(lines, total, page, pageSize, start, end)
    }

    /** The records after [since], newest first, at most [limit] of them; what a live view appends. */
    fun since(
        deployment: DeploymentEntity,
        since: Instant,
        limit: Int,
        search: String?,
        deploymentOnly: Boolean = true,
        now: Instant = Instant.now(),
    ): DeploymentLogPage {
        require(limit in 1..MAX_PAGE_SIZE) { "limit must be between 1 and $MAX_PAGE_SIZE" }

        // the query's own time filter, exclusive at the start: the caller names the newest record
        // it has, and the window parameters cannot exclude a boundary
        val filter = "${filter(deployment, search, deploymentOnly)} _time:($since, $now]"
        val lines =
            victoriaLogsManager
                .query("$filter | sort by (_time) desc", since, now.plusSeconds(1), limit, null, tenant(deployment))
                .toLines(deployment)

        return DeploymentLogPage(lines, lines.size.toLong(), 0, limit, since, now)
    }

    private fun tenant(deployment: DeploymentEntity) =
        LogsTenant(deployment.service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

    /**
     * The stream the server writes into, then the deployment within it as a plain field - one
     * stream per deployment would multiply streams for nothing - and then the search.
     *
     * Dropping the deployment widens the read to the whole stream. The stream key is the guard: it
     * names one service in one environment under one tenant.
     */
    private fun filter(
        deployment: DeploymentEntity,
        search: String?,
        deploymentOnly: Boolean,
    ): String {
        val stream =
            "_stream:{tenant_resource_id=${quoted(deployment.service.resourceGroup.tenant.resourceId)}," +
                "environment_resource_id=${quoted(deployment.environment.resourceId)}," +
                "service_resource_id=${quoted(deployment.service.resourceId)}," +
                "scope=\"$SCOPE\"}"
        val own =
            if (deploymentOnly) " deployment_resource_id:${quoted(deployment.resourceId)}" else ""
        val phrase = search?.takeIf { it.isNotBlank() }?.let { " _msg:i(${phrase(it)})" }.orEmpty()

        return "$stream$own$phrase"
    }

    private fun quoted(resourceId: EntityResourceId): String {
        // resource ids are generated, but this one crosses into a query string
        require(RESOURCE_ID.matches(resourceId.id)) { "unexpected resource id '$resourceId'" }
        return "\"$resourceId\""
    }

    /** A search term is whatever the user typed; quoted so nothing in it can end the phrase early. */
    private fun phrase(search: String) = "\"" + search.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun List<LogRecord>.toLines(deployment: DeploymentEntity): List<DeploymentLogLine> =
        map { record ->
            DeploymentLogLine(
                time = record.time,
                message = record.message,
                level = record.level(),
                server = record.fields[SERVER_FIELD],
                version = record.deploymentResourceId()?.let { version(it, deployment) },
            )
        }

    private fun LogRecord.deploymentResourceId() = fields[DEPLOYMENT_FIELD]?.takeIf { it.isNotBlank() }?.let(::DeploymentResourceId)

    /**
     * The version of [id], from the cache or a lookup; null when it names nothing the reader may
     * see. A record's deployment field is written by a server, so the permissions decide what a
     * line may report. [deployment] is the one being read, whose version the caller holds.
     */
    private fun version(
        id: DeploymentResourceId,
        deployment: DeploymentEntity,
    ): Int? {
        versions[id]?.let { return it }
        if (id == deployment.resourceId) return deployment.version.also { versions[id] = it }

        if (versions.size >= MAX_CACHED_VERSIONS) versions.clear()

        val permissions = ResourcePermissions.tenantPermissions(deployment.service.resourceGroup.tenant.name)
        return deploymentService.get(id, permissions)?.version?.also { versions[id] = it }
    }

    /**
     * Nobody agrees where a level goes, so all three places are tried: a field the writer shipped,
     * a level inside a json message, then the journal's priority, which is all a plain text line
     * has. A record that carries none has no level.
     */
    private fun LogRecord.level(): LogLevel? =
        LEVEL_FIELDS.firstNotNullOfOrNull { fields[it]?.let(LogLevel::ofWord) }
            ?: message.jsonLevel()
            ?: fields[PRIORITY_FIELD]?.toIntOrNull()?.let(LogLevel::ofPriority)

    /**
     * A writer logging json puts the level in the message. The store flattens nested json on
     * ingest, so the dotted name is looked up both as a key and as a path.
     */
    private fun String.jsonLevel(): LogLevel? {
        if (!trimStart().startsWith("{")) return null
        val root = runCatching { mapper.readTree(this) }.getOrNull()?.takeIf { it.isObject } ?: return null

        return LEVEL_FIELDS.firstNotNullOfOrNull { name ->
            val node =
                root.get(name)
                    ?: name.split(".").fold<String, JsonNode?>(root) { parent, part -> parent?.get(part) }
            node?.takeIf { it.isTextual }?.asText()?.let(LogLevel::ofWord)
        }
    }

    companion object {
        /** How far back a page can reach; the store's retention bounds it anyway. */
        val WINDOW: Duration = Duration.ofDays(7)

        const val DEFAULT_PAGE_SIZE = 100

        const val MAX_PAGE_SIZE = 500

        /** What the vector_service role writes as the records' scope. */
        private const val SCOPE = "service"

        private const val COUNT_FIELD = "n"

        /** The journal's syslog priority; the last place a level is looked for. */
        private const val PRIORITY_FIELD = "priority"
        private const val SERVER_FIELD = "server_resource_id"

        /** What the vector_service role labels a record's deployment with. */
        private const val DEPLOYMENT_FIELD = "deployment_resource_id"

        /** Deployments held at once; a resource id and an int, so this is kilobytes. */
        private const val MAX_CACHED_VERSIONS = 1000

        /** The names a writer files its level under; the store flattens a nested one to a dotted key. */
        private val LEVEL_FIELDS =
            listOf("level", "log.level", "log_level", "loglevel", "severity", "severity_text", "error_severity")

        private val RESOURCE_ID = Regex("^[a-z0-9]{1,64}$")
    }
}
