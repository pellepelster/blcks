package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.controller.services.pages.model.PageMetrics
import java.time.Instant

data class PageMetricsResponse(
    val range: String,
    val start: Instant,
    val end: Instant,
    val stepSeconds: Long,
    val buckets: List<Instant>,
    val series: List<PageMetricsSeriesResponse>,
    val statusCodes: List<PageMetricsStatusCodeResponse>,
    val bytes: List<Long>,
    val totalRequests: Long,
    val errorRequests: Long,
    val errorRate: Double,
    val totalBytes: Long,
    val userAgents: List<PageUserAgentResponse>,
)

data class PageUserAgentResponse(
    val group: String,
    val values: List<Long>,
    val requests: Long,
)

data class PageMetricsSeriesResponse(
    val statusClass: String,
    val values: List<Long>,
    val total: Long,
)

data class PageMetricsStatusCodeResponse(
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
