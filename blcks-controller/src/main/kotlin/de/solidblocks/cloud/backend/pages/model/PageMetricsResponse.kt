package de.solidblocks.cloud.backend.pages.model

import java.time.Instant

/**
 * Request counts for a page over a selectable window, bucketed so the number of columns
 * stays between 24 and 30. [series] always carries all four status classes in `2xx` to
 * `5xx` order — a class without traffic is a run of zeros — and every `values` list is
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
    /** Requests over the whole window; the sum of [series]. */
    val totalRequests: Long,
    /** The 4xx and 5xx share of [totalRequests]. */
    val errorRequests: Long,
    /** [errorRequests] divided by [totalRequests]; zero when nothing was served. */
    val errorRate: Double,
    /** Bytes served over the whole window; the sum of [bytes]. */
    val totalBytes: Long,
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
