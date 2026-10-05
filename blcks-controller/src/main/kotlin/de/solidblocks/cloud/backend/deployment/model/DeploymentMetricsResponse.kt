package de.solidblocks.cloud.backend.deployment.model

import de.solidblocks.cloud.backend.deployment.DeploymentMetrics
import java.time.Instant

data class DeploymentMetricsResponse(
    val range: String,
    val stepSeconds: Long,
    val buckets: List<Instant>,
    val charts: List<DeploymentMetricsChartResponse>,
    val markers: List<DeploymentMetricsMarkerResponse>,
)

data class DeploymentMetricsMarkerResponse(
    val id: String,
    val resourceId: String,
    val version: Int,
    val at: Instant,
)

data class DeploymentMetricsChartResponse(
    val id: String,
    val lines: List<DeploymentMetricsLineResponse>,
)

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
