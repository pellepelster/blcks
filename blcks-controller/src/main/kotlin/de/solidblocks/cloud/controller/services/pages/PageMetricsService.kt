package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.metrics.TimeSeriesGrid
import de.solidblocks.cloud.backend.metrics.UserAgentClassifier
import de.solidblocks.cloud.backend.metrics.UserAgentGroup
import de.solidblocks.cloud.controller.services.pages.model.PageMetrics
import de.solidblocks.cloud.controller.services.pages.model.PageMetricsSeries
import de.solidblocks.cloud.controller.services.pages.model.PageMetricsStatusCodeSeries
import de.solidblocks.cloud.controller.services.pages.model.PageUserAgentSummary
import de.solidblocks.cloud.controller.services.pages.model.StatusClass
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.victorialogs.LogsTenant
import de.solidblocks.victorialogs.StatsSeries
import de.solidblocks.victorialogs.VictoriaLogsManager
import org.springframework.stereotype.Component
import java.time.Instant

/**
 * Request counts and served bytes for a page, computed from the caddy access logs the
 * log store holds. One query carries both aggregations, so the two charts always share
 * the same buckets.
 *
 * The status codes are folded into classes here rather than in the query: grouping by
 * class in LogsQL would throw the exact codes away, and the chart's tooltip needs them.
 * Codes are a small bounded set, so grouping by the raw value stays cheap.
 */
@Component
class PageMetricsService(
    private val victoriaLogsManager: VictoriaLogsManager,
) {
    /**
     * [environment] narrows the read to what one environment of the page served. Left out, every
     * environment it serves is counted together, which is the page as a whole.
     */
    fun metrics(
        page: ServiceEntity,
        range: MetricsRange,
        environment: EnvironmentResourceId? = null,
        now: Instant = Instant.now(),
    ): PageMetrics {
        val grid = TimeSeriesGrid(range, now)
        return fold(
            grid,
            // caddy's access logs sit in the root tenant, told apart by their stream fields
            victoriaLogsManager.statsQueryRange(query(page, environment), grid.start, grid.end, range.step, LogsTenant.ROOT),
            userAgents(page, environment, grid),
        )
    }

    /**
     * Who asked, bucketed on the same grid as the charts. A second query rather than
     * another aggregation on the first: one `stats` pipe carries one grouping, and a
     * `by (status, user_agent)` would multiply the chart's series by every distinct
     * agent to get here.
     *
     * VictoriaLogs does the counting and answers one series per distinct agent - a few
     * hundred for a busy page - so the classification runs once per agent rather than
     * once per request, and the totals are the buckets summed, which is what keeps the
     * summary and the history from ever disagreeing.
     */
    private fun userAgents(
        page: ServiceEntity,
        environment: EnvironmentResourceId?,
        grid: TimeSeriesGrid,
    ): List<PageUserAgentSummary> {
        val series =
            victoriaLogsManager.statsQueryRange(
                "${streamFilter(page, environment)} | stats by ($USER_AGENT_FIELD) count() $REQUESTS_AGGREGATION",
                grid.start,
                grid.end,
                grid.range.step,
                LogsTenant.ROOT,
            )

        val byGroup = sortedMapOf<UserAgentGroup, LongArray>(compareBy { it.ordinal })
        series.forEach { result ->
            if (result.name != REQUESTS_AGGREGATION) return@forEach
            // records shipped before the agent was logged carry no field at all
            val agent = result.labels[USER_AGENT_FIELD].orEmpty()
            val group = if (agent.isBlank()) UserAgentGroup.OTHER else UserAgentClassifier.classify(agent)
            grid.add(byGroup.getOrPut(group) { grid.emptyValues() }, result.points)
        }

        return cap(byGroup.map { (group, values) -> PageUserAgentSummary(group, values.toList()) }, grid)
    }

    /**
     * Largest first, and never more series than a legend can carry: what falls past the
     * cap is added to [UserAgentGroup.OTHER] rather than dropped, so the summary still
     * accounts for every request. Inert while the groups themselves number [MAX_SERIES],
     * and the guard the chart needs if that list ever grows.
     */
    private fun cap(
        summaries: List<PageUserAgentSummary>,
        grid: TimeSeriesGrid,
    ): List<PageUserAgentSummary> {
        val ranked = summaries.sortedByDescending { it.requests }
        if (ranked.size <= MAX_SERIES) return ranked

        val kept = ranked.take(MAX_SERIES - 1).filter { it.group != UserAgentGroup.OTHER }
        val rest = ranked - kept.toSet()
        val other = grid.emptyValues()
        rest.forEach { summary ->
            summary.values.forEachIndexed { index, value -> other[index] += value }
        }
        return (kept + PageUserAgentSummary(UserAgentGroup.OTHER, other.toList()))
            .sortedByDescending { it.requests }
    }

    /**
     * A stream filter is the fast path: the tenant, the service and the environment are all
     * stream fields (see the `vector_controller` role), so whole streams are skipped without a
     * record being read. Naming an environment is therefore as cheap as leaving it out.
     *
     * A record that predates caddy labelling its environment carries no such field and is in no
     * environment's stream, so it counts towards the page as a whole and towards no single
     * environment.
     */
    private fun query(
        page: ServiceEntity,
        environment: EnvironmentResourceId?,
    ) = "${streamFilter(page, environment)} | stats by (status) count() $REQUESTS_AGGREGATION, sum(size) $BYTES_AGGREGATION"

    private fun streamFilter(
        page: ServiceEntity,
        environment: EnvironmentResourceId?,
    ) = "_stream:{tenant_resource_id=${quoted(page.resourceGroup.tenant.resourceId)}," +
        "service_resource_id=${quoted(page.resourceId)}" +
        environment?.let { ",environment_resource_id=${quoted(it)}" }.orEmpty() +
        "}"

    private fun quoted(resourceId: EntityResourceId): String {
        // resource ids are generated, but this one crosses into a query string
        require(RESOURCE_ID.matches(resourceId.id)) { "unexpected resource id '$resourceId'" }
        return "\"$resourceId\""
    }

    private fun fold(
        grid: TimeSeriesGrid,
        series: List<StatsSeries>,
        userAgents: List<PageUserAgentSummary>,
    ): PageMetrics {
        val requestsByCode = sortedMapOf<String, LongArray>()
        val bytes = grid.emptyValues()

        series.forEach { result ->
            val status = result.labels["status"]?.takeIf { it.isNotBlank() } ?: return@forEach
            // the same guard for both aggregations, so the byte totals and the request
            // totals always count the same records
            if (StatusClass.of(status) == null) return@forEach

            when (result.name) {
                REQUESTS_AGGREGATION ->
                    grid.add(requestsByCode.getOrPut(status) { grid.emptyValues() }, result.points)

                BYTES_AGGREGATION -> grid.add(bytes, result.points)
            }
        }

        val perClass = StatusClass.entries.associateWith { grid.emptyValues() }
        requestsByCode.forEach { (status, counts) ->
            val target = perClass.getValue(StatusClass.of(status)!!)
            counts.forEachIndexed { index, value -> target[index] += value }
        }

        return PageMetrics(
            range = grid.range,
            start = grid.start,
            end = grid.end,
            bucketStarts = grid.bucketStarts,
            classSeries = StatusClass.entries.map { PageMetricsSeries(it, perClass.getValue(it).toList()) },
            statusCodeSeries =
                requestsByCode.map { (status, counts) ->
                    PageMetricsStatusCodeSeries(status, StatusClass.of(status)!!, counts.toList())
                },
            bytesValues = bytes.toList(),
            userAgents = userAgents,
        )
    }

    companion object {
        private val RESOURCE_ID = Regex("^[a-z0-9]{1,64}$")
        private const val REQUESTS_AGGREGATION = "requests"
        private const val BYTES_AGGREGATION = "bytes"

        /** The plain field vector lifts out of the caddy access log's request headers. */
        private const val USER_AGENT_FIELD = "user_agent"

        /** Client series the history chart carries at most, the rest folded into `other`. */
        const val MAX_SERIES = 20
    }
}
