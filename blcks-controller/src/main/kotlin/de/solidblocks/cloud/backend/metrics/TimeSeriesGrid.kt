package de.solidblocks.cloud.backend.metrics

import de.solidblocks.victorialogs.StatsPoint
import java.time.Instant

/**
 * The dense bucket grid a stats_query_range answer is folded onto. The grid is aligned
 * to the epoch on step boundaries - the same grid the log store buckets on, so returned
 * points land on bucket starts instead of between them - and [end] is exclusive.
 *
 * The store omits buckets without records rather than sending zeros, so points are
 * placed onto the grid by their own timestamp instead of zipped, and everything outside
 * the window is ignored.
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

    /** A zeroed value array matching the grid, for [add] to accumulate into. */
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
