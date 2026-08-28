package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.metrics.UserAgentGroup
import java.time.Instant

/** The response classes the chart stacks. 1xx and anything unparseable map to none. */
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

/** Requests per bucket for one status class; [values] is aligned to the bucket list. */
data class PageMetricsSeries(
    val statusClass: StatusClass,
    val values: List<Long>,
) {
    val total = values.sum()
}

/** The same, per exact status code, which is what the chart's tooltip shows. */
data class PageMetricsStatusCodeSeries(
    val status: String,
    val statusClass: StatusClass,
    val values: List<Long>,
) {
    val total = values.sum()
}

/**
 * Requests attributed to one kind of client, per bucket and in total. [values] is
 * aligned to the same bucket list as the other series, so the distribution summary and
 * the history chart are two readings of one number.
 */
data class PageUserAgentSummary(
    val group: UserAgentGroup,
    val values: List<Long>,
) {
    val requests = values.sum()
}

/**
 * A page's request counts and served bytes over [range]. [classSeries] always carries
 * all four status classes in declaration order, a class without traffic being a run of
 * zeros, so nothing downstream has to invent a missing series. Every values list -
 * including [bytesValues] - is aligned to [bucketStarts] index by index.
 */
data class PageMetrics(
    val range: MetricsRange,
    val start: Instant,
    /** Exclusive: the end of the last bucket, not its start. */
    val end: Instant,
    val bucketStarts: List<Instant>,
    val classSeries: List<PageMetricsSeries>,
    val statusCodeSeries: List<PageMetricsStatusCodeSeries>,
    /** Bytes served per bucket, summed over the same records the request counts cover. */
    val bytesValues: List<Long>,
    /**
     * Who asked, over the whole window, largest first and groups without traffic left
     * out. Counts every record the window holds, including the status codes the charts
     * drop, so it does not have to agree with [totalRequests].
     */
    val userAgents: List<PageUserAgentSummary> = emptyList(),
) {
    /**
     * Requests over the whole window. The sum of the four classes rather than of
     * everything served, so this and the chart can never disagree: status codes outside
     * 2xx-5xx are dropped from both.
     */
    val totalRequests = classSeries.sumOf { it.total }

    val errorRequests = classSeries.filter { it.statusClass.isError }.sumOf { it.total }

    val errorRate = if (totalRequests == 0L) 0.0 else errorRequests.toDouble() / totalRequests

    val totalBytes = bytesValues.sum()
}
