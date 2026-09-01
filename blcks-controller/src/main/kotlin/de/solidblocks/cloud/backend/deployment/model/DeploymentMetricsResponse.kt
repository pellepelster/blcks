package de.solidblocks.cloud.backend.deployment.model

import de.solidblocks.cloud.backend.deployment.DeploymentMetrics
import java.time.Instant

/**
 * What a deployment's machine was doing over one window. Every chart is on [buckets] - the start
 * of each, oldest first, on the grid a page's metrics share - so the view renders one axis for all
 * of them; [stepSeconds] is the bucket width, which is what picks the resolution of the labels on
 * it.
 */
data class DeploymentMetricsResponse(
    val range: String,
    val stepSeconds: Long,
    val buckets: List<Instant>,
    val charts: List<DeploymentMetricsChartResponse>,
)

/**
 * The readings of one chart. What it is called and what its values are in come from the type's
 * metric config, which the console reads first - stated there and nowhere else, so the two cannot
 * drift; this answers by [id] alone.
 */
data class DeploymentMetricsChartResponse(
    val id: String,
    val lines: List<DeploymentMetricsLineResponse>,
)

/** A value per bucket, null where the machine reported nothing - which is not a zero. */
data class DeploymentMetricsLineResponse(
    val label: String,
    val values: List<Double?>,
)

fun DeploymentMetrics.toResponse() =
    DeploymentMetricsResponse(
        range = range.key,
        stepSeconds = range.step.seconds,
        buckets = buckets,
        charts =
            charts.map { chart ->
                DeploymentMetricsChartResponse(
                    chart.id,
                    chart.lines.map { DeploymentMetricsLineResponse(it.label, it.values) },
                )
            },
    )
