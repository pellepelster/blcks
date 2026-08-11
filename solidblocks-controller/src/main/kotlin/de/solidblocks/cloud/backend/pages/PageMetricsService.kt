package de.solidblocks.cloud.backend.pages

import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.metrics.TimeSeriesGrid
import de.solidblocks.cloud.model.services.ServiceEntity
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
    fun metrics(
        page: ServiceEntity,
        range: MetricsRange,
        now: Instant = Instant.now(),
    ): PageMetrics {
        val grid = TimeSeriesGrid(range, now)
        return fold(grid, victoriaLogsManager.statsQueryRange(query(page), grid.start, grid.end, range.step))
    }

    /**
     * A stream filter is the fast path: tenant and service resource id are both stream
     * fields, so whole streams are skipped without reading a record. The environment is
     * deliberately not part of it — caddy only labels records with one once the page has
     * an active deployment, so a page's records live in two streams across a rollout and
     * filtering on the environment would lose the older half.
     */
    private fun query(page: ServiceEntity) =
        "_stream:{tenant_resource_id=${quoted(page.resourceGroup.tenant.resourceId.id)}," +
            "service_resource_id=${quoted(page.resourceId.id)}} " +
            "| stats by (status) count() $REQUESTS_AGGREGATION, sum(size) $BYTES_AGGREGATION"

    private fun quoted(resourceId: String): String {
        // resource ids are generated, but this one crosses into a query string
        require(RESOURCE_ID.matches(resourceId)) { "unexpected resource id '$resourceId'" }
        return "\"$resourceId\""
    }

    private fun fold(
        grid: TimeSeriesGrid,
        series: List<StatsSeries>,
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
        )
    }

    companion object {
        private val RESOURCE_ID = Regex("^[a-z0-9]{1,64}$")
        private const val REQUESTS_AGGREGATION = "requests"
        private const val BYTES_AGGREGATION = "bytes"
    }
}
