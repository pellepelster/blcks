package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.victorialogs.LogRecord
import de.solidblocks.victorialogs.LogsTenant
import de.solidblocks.victorialogs.VictoriaLogsManager
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

data class DeploymentLogLine(
    val time: Instant,
    val message: String,
    /** The journal's syslog priority, 0 (emergency) to 7 (debug); null when the record has none. */
    val priority: Int?,
    val unit: String?,
    val server: String?,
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
 * Reads the journal a deployment's machine shipped to the log store: the records the
 * vector_service role labelled with this deployment, filed under the tenant and environment the
 * machine's token names - the same pair [de.solidblocks.cloud.backend.service.JavaSpringService]
 * mints that token for, never the root tenant the platform's own writers use.
 *
 * A page is read newest first out of a window that ends at [page]'s `until`: the caller freezes
 * that end on its first page and hands it back for the following ones, so the offsets stay put
 * while new records arrive. [since] is the live counterpart, everything after a point in time.
 */
@Component
class DeploymentLogsService(
    private val victoriaLogsManager: VictoriaLogsManager,
) {
    fun page(
        deployment: DeploymentEntity,
        page: Int,
        pageSize: Int,
        search: String?,
        until: Instant?,
        now: Instant = Instant.now(),
    ): DeploymentLogPage {
        require(page >= 0) { "page must not be negative" }
        require(pageSize in 1..MAX_PAGE_SIZE) { "page size must be between 1 and $MAX_PAGE_SIZE" }

        val end = until ?: now
        val start = end.minus(WINDOW)
        val filter = filter(deployment, search)
        val tenant = tenant(deployment)

        val lines =
            victoriaLogsManager
                .query("$filter | sort by (_time) desc", start, end, pageSize, page * pageSize, tenant)
                .map { it.toLine() }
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
        now: Instant = Instant.now(),
    ): DeploymentLogPage {
        require(limit in 1..MAX_PAGE_SIZE) { "limit must be between 1 and $MAX_PAGE_SIZE" }

        // the query's own time filter, exclusive at the start: the caller names the newest record
        // it has, and the window parameters cannot exclude a boundary
        val filter = "${filter(deployment, search)} _time:($since, $now]"
        val lines =
            victoriaLogsManager
                .query("$filter | sort by (_time) desc", since, now.plusSeconds(1), limit, null, tenant(deployment))
                .map { it.toLine() }

        return DeploymentLogPage(lines, lines.size.toLong(), 0, limit, since, now)
    }

    private fun tenant(deployment: DeploymentEntity) =
        LogsTenant(deployment.service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

    /**
     * The stream the machine writes into, then the deployment within it - the deployment is a
     * plain field, one stream per deployment would multiply streams for nothing - and the
     * search, the one part of a query that is not a generated id.
     */
    private fun filter(
        deployment: DeploymentEntity,
        search: String?,
    ): String {
        val stream =
            "_stream:{tenant_resource_id=${quoted(deployment.service.resourceGroup.tenant.resourceId)}," +
                "environment_resource_id=${quoted(deployment.environment.resourceId)}," +
                "service_resource_id=${quoted(deployment.service.resourceId)}," +
                "scope=\"$SCOPE\"}"
        val own = "deployment_resource_id:${quoted(deployment.resourceId)}"
        val phrase = search?.takeIf { it.isNotBlank() }?.let { " _msg:i(${phrase(it)})" }.orEmpty()

        return "$stream $own$phrase"
    }

    private fun quoted(resourceId: EntityResourceId): String {
        // resource ids are generated, but this one crosses into a query string
        require(RESOURCE_ID.matches(resourceId.id)) { "unexpected resource id '$resourceId'" }
        return "\"$resourceId\""
    }

    /** A search term is whatever the user typed; quoted so nothing in it can end the phrase early. */
    private fun phrase(search: String) = "\"" + search.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun LogRecord.toLine() =
        DeploymentLogLine(
            time = time,
            message = message,
            priority = fields[PRIORITY_FIELD]?.toIntOrNull(),
            unit = fields[UNIT_FIELD],
            server = fields[SERVER_FIELD],
        )

    companion object {
        /** How far back a page can reach; the store's retention bounds it anyway. */
        val WINDOW: Duration = Duration.ofDays(7)

        const val DEFAULT_PAGE_SIZE = 100

        const val MAX_PAGE_SIZE = 500

        /** What the vector_service role writes as the records' scope. */
        private const val SCOPE = "service"

        private const val COUNT_FIELD = "n"
        private const val PRIORITY_FIELD = "priority"
        private const val UNIT_FIELD = "unit"
        private const val SERVER_FIELD = "server_resource_id"

        private val RESOURCE_ID = Regex("^[a-z0-9]{1,64}$")
    }
}
