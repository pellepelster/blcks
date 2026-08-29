package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.victorialogs.MetricSeries
import de.solidblocks.victorialogs.VictoriaMetricsManager
import org.springframework.stereotype.Service
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/** One chart of a deployment's machine: what it measures, and a line per thing measured. */
data class DeploymentMetricsChart(
    val id: String,
    val unit: MetricsUnit,
    val lines: List<DeploymentMetricsLine>,
)

/** One line: what it is about - a mountpoint, a direction - and a value per bucket, gaps as null. */
data class DeploymentMetricsLine(
    val label: String,
    val values: List<Double?>,
)

/** What a chart's values are in; the console formats and labels by it, so it is a wire name. */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class MetricsUnit {
    /** 0 to 100. */
    percent,

    /** Bytes per second. */
    bytes_per_second,
}

/** The charts of one deployment over one window, on the grid every chart shares. */
data class DeploymentMetrics(
    val range: MetricsRange,
    val buckets: List<Instant>,
    val charts: List<DeploymentMetricsChart>,
)

/**
 * What the machine of a deployment is doing: how hot, how full, how busy. The readings are the
 * ones its shipper writes - see the `vector_service` role - so a deployment whose machine predates
 * that shipper has none, and answers a window of empty charts rather than an error.
 *
 * Every chart is asked for on the same grid, so the buckets line up across them by construction
 * and the view can render one axis for all of them.
 */
@Service
class DeploymentMetricsService(
    private val victoriaMetricsManager: VictoriaMetricsManager,
) {
    fun metrics(
        deployment: DeploymentEntity,
        range: MetricsRange,
        now: Instant = Instant.now(),
    ): DeploymentMetrics {
        val end = now.truncatedTo(ChronoUnit.SECONDS)
        val start = end.minus(range.step.multipliedBy(range.buckets.toLong()))
        val buckets = (0 until range.buckets).map { start.plus(range.step.multipliedBy(it.toLong() + 1)) }

        val server = deployment.server?.resourceId

        return DeploymentMetrics(
            range,
            buckets,
            if (server == null) emptyList() else charts(server, start, end, range, buckets),
        )
    }

    private fun charts(
        server: ServerResourceId,
        start: Instant,
        end: Instant,
        range: MetricsRange,
        buckets: List<Instant>,
    ): List<DeploymentMetricsChart> {
        val of = """{server_resource_id="${server.id}"}"""
        // A rate is computed over the bucket it belongs to, but never over less than
        // [MIN_RATE_WINDOW]: a rate needs two samples inside its window, and the shortest windows
        // have buckets as narrow as the interval the shipper samples at - one of those can hold a
        // single sample, which answers nothing rather than a low number.
        val window = "${maxOf(range.step, MIN_RATE_WINDOW).seconds}s"

        return listOf(
            DeploymentMetricsChart(
                CPU_CHART,
                MetricsUnit.percent,
                lines(
                    victoriaMetricsManager.queryRange(
                        // what the machine was not idle for, which is what "busy" means for a cpu
                        """100 * (1 - avg(rate(host_cpu_seconds_total{server_resource_id="${server.id}",mode="idle"}[$window])))""",
                        start,
                        end,
                        range.step,
                    ),
                    buckets,
                ) { CPU_LINE },
            ),
            DeploymentMetricsChart(
                MEMORY_CHART,
                MetricsUnit.percent,
                lines(
                    victoriaMetricsManager.queryRange(
                        """100 * (1 - host_memory_available_bytes$of / host_memory_total_bytes$of)""",
                        start,
                        end,
                        range.step,
                    ),
                    buckets,
                ) { MEMORY_LINE },
            ),
            DeploymentMetricsChart(
                DISK_CHART,
                MetricsUnit.percent,
                lines(
                    victoriaMetricsManager.queryRange(
                        """100 * (1 - host_filesystem_free_bytes$of / host_filesystem_total_bytes$of)""",
                        start,
                        end,
                        range.step,
                    ),
                    buckets,
                    // one line per filesystem: the root disk filling up and the volume filling up
                    // are different problems with different answers
                ) { it.labels[MOUNTPOINT_LABEL] ?: DISK_CHART },
            ),
            DeploymentMetricsChart(
                NETWORK_CHART,
                MetricsUnit.bytes_per_second,
                lines(
                    victoriaMetricsManager.queryRange(
                        """sum(rate(host_network_receive_bytes_total$of[$window]))""",
                        start,
                        end,
                        range.step,
                    ),
                    buckets,
                ) { RECEIVE_LINE } +
                    lines(
                        victoriaMetricsManager.queryRange(
                            """sum(rate(host_network_transmit_bytes_total$of[$window]))""",
                            start,
                            end,
                            range.step,
                        ),
                        buckets,
                    ) { TRANSMIT_LINE },
            ),
        )
    }

    /**
     * The answered series on the shared grid. A point is filed under the bucket it falls in, and a
     * bucket the store answered nothing for stays null - a gap in a machine's readings is the
     * machine having been down or not yet shipping, which a zero would misreport as idle.
     */
    private fun lines(
        series: List<MetricSeries>,
        buckets: List<Instant>,
        label: (MetricSeries) -> String,
    ): List<DeploymentMetricsLine> =
        series
            .map { one ->
                val byBucket = one.points.associate { it.timestamp.epochSecond to it.value }
                DeploymentMetricsLine(label(one), buckets.map { byBucket[it.epochSecond] })
            }.sortedBy { it.label }

    companion object {
        const val CPU_CHART = "cpu"
        const val MEMORY_CHART = "memory"
        const val DISK_CHART = "disk"
        const val NETWORK_CHART = "network"

        const val CPU_LINE = "used"
        const val MEMORY_LINE = "used"
        const val RECEIVE_LINE = "received"
        const val TRANSMIT_LINE = "transmitted"

        /** What `host_metrics` calls the filesystem a reading is about. */
        const val MOUNTPOINT_LABEL = "mountpoint"

        /**
         * Shortest window a rate is computed over: four samples at the interval the `vector_service`
         * role defaults to, so a counter still has something to differentiate on the 15 minute view.
         * It costs nothing where the buckets are already wider - the window is the bucket then.
         */
        val MIN_RATE_WINDOW: Duration = Duration.ofMinutes(2)
    }
}
