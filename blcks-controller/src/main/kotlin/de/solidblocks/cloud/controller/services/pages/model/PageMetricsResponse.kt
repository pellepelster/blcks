package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.controller.services.pages.model.PageMetrics
import java.time.Instant

/**
 * Request counts for a page over a selectable window, bucketed so the number of columns
 * stays between 24 and 30. [series] always carries all four status classes in `2xx` to
 * `5xx` order - a class without traffic is a run of zeros - and every `values` list is
 * aligned to [buckets] index by index.
 */
data class PageMetricsResponse(
    /** The window that was served: `24h`, `7d` or `30d`. */
    val range: String,
    val start: Instant,
    /** Exclusive end of the last bucket. */
    val end: Instant,
    /** Bucket width in seconds: 3600, 21600 or 86400. */
    val stepSeconds: Long,
    /** Start of each bucket, oldest first. */
    val buckets: List<Instant>,
    val series: List<PageMetricsSeriesResponse>,
    /** Per exact status code, for the chart's tooltip; empty when nothing was served. */
    val statusCodes: List<PageMetricsStatusCodeResponse>,
    /** Bytes served per bucket, aligned to [buckets]; covers the same records as [series]. */
    val bytes: List<Long>,
    val totalRequests: Long,
    /** The 4xx and 5xx share of [totalRequests]. */
    val errorRequests: Long,
    /** [errorRequests] divided by [totalRequests]; zero when nothing was served. */
    val errorRate: Double,
    val totalBytes: Long,
    /**
     * Who asked over the whole window, largest first. Counts every record in the window,
     * including status codes the charts leave out, so its total may exceed
     * [totalRequests]; empty for a page whose records predate user agent logging.
     */
    val userAgents: List<PageUserAgentResponse>,
)

data class PageUserAgentResponse(
    /** Stable group key, e.g. `anthropic`, `chrome`, `security-scanner`, `other`. */
    val group: String,
    /** Requests per bucket, aligned to the same buckets as the other series. */
    val values: List<Long>,
    val requests: Long,
)

data class PageMetricsSeriesResponse(
    /** `2xx`, `3xx`, `4xx` or `5xx`. */
    val statusClass: String,
    val values: List<Long>,
    val total: Long,
)

data class PageMetricsStatusCodeResponse(
    /** The exact code, e.g. `200`. */
    val status: String,
    val statusClass: String,
    val values: List<Long>,
    val total: Long,
)

fun PageMetrics.toResponse() =
    PageMetricsResponse(
        range = range.key,
        start = start,
        end = end,
        stepSeconds = range.step.seconds,
        buckets = bucketStarts,
        series =
            classSeries.map {
                PageMetricsSeriesResponse(it.statusClass.key, it.values, it.total)
            },
        statusCodes =
            statusCodeSeries.map {
                PageMetricsStatusCodeResponse(it.status, it.statusClass.key, it.values, it.total)
            },
        bytes = bytesValues,
        totalRequests = totalRequests,
        errorRequests = errorRequests,
        errorRate = errorRate,
        totalBytes = totalBytes,
        userAgents = userAgents.map { PageUserAgentResponse(it.group.key, it.values, it.requests) },
    )
