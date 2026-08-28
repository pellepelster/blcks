package de.solidblocks.cloud.backend.deployment.model

import de.solidblocks.cloud.backend.deployment.DeploymentMetrics
import de.solidblocks.cloud.backend.deployment.MetricsUnit
import java.time.Instant

/**
 * What a deployment's machine was doing over one window. Every chart is on [buckets], so the view
 * renders one axis for all of them; [stepSeconds] is the bucket width, which is what picks the
 * resolution of the labels on it.
 */
data class DeploymentMetricsResponse(
    val range: String,
    val stepSeconds: Long,
    val buckets: List<Instant>,
    val charts: List<DeploymentMetricsChartResponse>,
)

data class DeploymentMetricsChartResponse(
    /** `cpu`, `memory`, `disk` or `network`; what the console titles and formats it by. */
    val id: String,
    val unit: MetricsUnit,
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
                    chart.unit,
                    chart.lines.map { DeploymentMetricsLineResponse(it.label, it.values) },
                )
            },
    )
