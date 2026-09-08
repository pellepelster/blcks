package de.solidblocks.cloud.backend.metrics

import de.solidblocks.victorialogs.StatsPoint
import java.time.Instant

/**
 * The dense bucket grid a stats_query_range answer is folded onto, aligned to the epoch on step
 * boundaries like the log store's own, so a returned point lands on a bucket start. [end] is
 * exclusive.
 *
 * The store omits buckets without records rather than sending zeros, so points are placed by their
 * own timestamp rather than zipped, and anything outside the window is ignored.
 */
class TimeSeriesGrid(
    val range: MetricsRange,
    now: Instant,
) {
    private val stepSeconds = range.step.seconds

    val start: Instant
    val end: Instant
    val bucketStarts: List<Instant>

    init {
        val lastBucket = Instant.ofEpochSecond(now.epochSecond / stepSeconds * stepSeconds)
        start = lastBucket.minusSeconds(stepSeconds * (range.buckets - 1))
        end = lastBucket.plusSeconds(stepSeconds)
        bucketStarts = (0 until range.buckets).map { start.plusSeconds(stepSeconds * it) }
    }

    fun emptyValues() = LongArray(range.buckets)

    /** Adds [points] onto [target] at the index their timestamp falls into. */
    fun add(
        target: LongArray,
        points: List<StatsPoint>,
    ) {
        points.forEach { point ->
            val index = ((point.timestamp.epochSecond - start.epochSecond) / stepSeconds).toInt()
            if (index in 0 until range.buckets) target[index] += point.value.toLong()
        }
    }
}
