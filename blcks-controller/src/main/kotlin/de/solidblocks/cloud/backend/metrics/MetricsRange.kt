package de.solidblocks.cloud.backend.metrics

import java.time.Duration

/**
 * Window a metrics chart can be asked for, together with the bucket width that keeps the
 * number of columns between 24 and 30 - wider windows are not more columns, they are
 * wider buckets. Listed shortest first, which is the order the console offers them in.
 */
enum class MetricsRange(
    val key: String,
    val step: Duration,
    val buckets: Int,
) {
    LAST_15_MINUTES("15m", Duration.ofSeconds(30), 30),
    LAST_HOUR("1h", Duration.ofMinutes(2), 30),
    LAST_6_HOURS("6h", Duration.ofMinutes(15), 24),
    LAST_12_HOURS("12h", Duration.ofMinutes(30), 24),
    LAST_24_HOURS("24h", Duration.ofHours(1), 24),
    LAST_7_DAYS("7d", Duration.ofHours(6), 28),
    LAST_30_DAYS("30d", Duration.ofDays(1), 30),
    ;

    companion object {
        val DEFAULT = LAST_24_HOURS

        fun from(key: String?) = if (key == null) DEFAULT else entries.firstOrNull { it.key == key }
    }
}
