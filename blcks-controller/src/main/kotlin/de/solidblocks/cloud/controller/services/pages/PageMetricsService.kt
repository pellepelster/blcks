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

@Component
class PageMetricsService(
    private val victoriaLogsManager: VictoriaLogsManager,
) {
    fun metrics(
        page: ServiceEntity,
        range: MetricsRange,
        environment: EnvironmentResourceId? = null,
        now: Instant = Instant.now(),
    ): PageMetrics {
        val grid = TimeSeriesGrid(range, now)
        return fold(
            grid,
            victoriaLogsManager.statsQueryRange(query(page, environment), grid.start, grid.end, range.step, LogsTenant.ROOT),
            userAgents(page, environment, grid),
        )
    }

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
            val agent = result.labels[USER_AGENT_FIELD].orEmpty()
            val group = if (agent.isBlank()) UserAgentGroup.OTHER else UserAgentClassifier.classify(agent)
            grid.add(byGroup.getOrPut(group) { grid.emptyValues() }, result.points)
        }

        return cap(byGroup.map { (group, values) -> PageUserAgentSummary(group, values.toList()) }, grid)
    }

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

        private const val USER_AGENT_FIELD = "user_agent"

        const val MAX_SERIES = 20
    }
}
