package de.solidblocks.cloud.backend.metrics

import java.time.Duration

/**
 * Window a metrics chart can be asked for, together with the bucket width that keeps the
 * number of columns between 24 and 30 - wider windows are not more columns, they are
 * wider buckets. Listed shortest first, which is the order the console offers them in.
 */
enum class MetricsRange(
    val key: String,
    /** What the console offers it as; the backend names its own windows, as it names its charts. */
    val label: String,
    val step: Duration,
    val buckets: Int,
) {
    LAST_15_MINUTES("15m", "15 minutes", Duration.ofSeconds(30), 30),
    LAST_HOUR("1h", "1 hour", Duration.ofMinutes(2), 30),
    LAST_6_HOURS("6h", "6 hours", Duration.ofMinutes(15), 24),
    LAST_12_HOURS("12h", "12 hours", Duration.ofMinutes(30), 24),
    LAST_24_HOURS("24h", "24 hours", Duration.ofHours(1), 24),
    LAST_7_DAYS("7d", "7 days", Duration.ofHours(6), 28),
    LAST_30_DAYS("30d", "30 days", Duration.ofDays(1), 30),
    ;

    companion object {
        val DEFAULT = LAST_24_HOURS

        fun from(key: String?) = if (key == null) DEFAULT else entries.firstOrNull { it.key == key }
    }
}
