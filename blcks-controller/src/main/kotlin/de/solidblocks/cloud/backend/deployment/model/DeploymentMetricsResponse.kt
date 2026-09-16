package de.solidblocks.cloud.backend.deployment.model

import de.solidblocks.cloud.backend.deployment.DeploymentMetrics
import java.time.Instant

/**
 * What a deployment's server was doing over one window. Every chart is on [buckets], the start of
 * each, oldest first, on the grid a page's metrics share, so the view renders one axis for all of
 * them. [stepSeconds] is the bucket width, which picks the resolution of the labels. [markers]
 * are the rollouts made inside the window, oldest first; empty, never null, when there was none.
 */
data class DeploymentMetricsResponse(
    val range: String,
    val stepSeconds: Long,
    val buckets: List<Instant>,
    val charts: List<DeploymentMetricsChartResponse>,
    val markers: List<DeploymentMetricsMarkerResponse>,
)

/**
 * A rollout of the same service into the same environment, made inside the window. The console
 * draws it as a line across every chart, at [at], and names it by [version]; [id] is what a link
 * to the deployment's own view names.
 */
data class DeploymentMetricsMarkerResponse(
    val id: String,
    val resourceId: String,
    val version: Int,
    val at: Instant,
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
        markers = markers.map { DeploymentMetricsMarkerResponse(it.id.uuid.toString(), it.resourceId.id, it.version, it.at) },
    )
