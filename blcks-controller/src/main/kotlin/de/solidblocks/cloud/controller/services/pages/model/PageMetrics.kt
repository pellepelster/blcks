package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.metrics.UserAgentGroup
import java.time.Instant

enum class StatusClass(
    val key: String,
) {
    SUCCESS("2xx"),
    REDIRECT("3xx"),
    CLIENT_ERROR("4xx"),
    SERVER_ERROR("5xx"),
    ;

    val isError get() = this == CLIENT_ERROR || this == SERVER_ERROR

    companion object {
        fun of(status: String) =
            when (status.toIntOrNull()?.div(HTTP_STATUS_CLASS_DIVISOR)) {
                2 -> SUCCESS
                3 -> REDIRECT
                4 -> CLIENT_ERROR
                5 -> SERVER_ERROR
                else -> null
            }

        private const val HTTP_STATUS_CLASS_DIVISOR = 100
    }
}

data class PageMetricsSeries(
    val statusClass: StatusClass,
    val values: List<Long>,
) {
    val total = values.sum()
}

data class PageMetricsStatusCodeSeries(
    val status: String,
    val statusClass: StatusClass,
    val values: List<Long>,
) {
    val total = values.sum()
}

data class PageUserAgentSummary(
    val group: UserAgentGroup,
    val values: List<Long>,
) {
    val requests = values.sum()
}

data class PageMetrics(
    val range: MetricsRange,
    val start: Instant,
    val end: Instant,
    val bucketStarts: List<Instant>,
    val classSeries: List<PageMetricsSeries>,
    val statusCodeSeries: List<PageMetricsStatusCodeSeries>,
    val bytesValues: List<Long>,
    val userAgents: List<PageUserAgentSummary> = emptyList(),
) {
    val totalRequests = classSeries.sumOf { it.total }

    val errorRequests = classSeries.filter { it.statusClass.isError }.sumOf { it.total }

    val errorRate = if (totalRequests == 0L) 0.0 else errorRequests.toDouble() / totalRequests

    val totalBytes = bytesValues.sum()
}
