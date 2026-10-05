package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.metrics.TimeSeriesGrid
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsQueryContext
import de.solidblocks.cloud.controller.service.model.MetricsUnit
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.victorialogs.MetricSeries
import de.solidblocks.victorialogs.VictoriaMetricsManager
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.time.Duration
import java.time.Instant

data class DeploymentMetricsChart(
    val id: String,
    val title: String,
    val unit: MetricsUnit,
    val lines: List<DeploymentMetricsLine>,
)

data class DeploymentMetricsLine(
    val label: String,
    val values: List<Double?>,
)

data class DeploymentMetricsMarker(
    val id: DeploymentId,
    val resourceId: DeploymentResourceId,
    val version: Int,
    val at: Instant,
)

data class DeploymentMetrics(
    val range: MetricsRange,
    val buckets: List<Instant>,
    val charts: List<DeploymentMetricsChart>,
    val markers: List<DeploymentMetricsMarker> = emptyList(),
)

@Service
class DeploymentMetricsService(
    private val victoriaMetricsManager: VictoriaMetricsManager,
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
    @param:Lazy private val serviceService: ServiceService,
    @param:Lazy private val deploymentService: DeploymentService,
) {
    fun metrics(
        deployment: DeploymentEntity,
        range: MetricsRange,
        now: Instant = Instant.now(),
    ): DeploymentMetrics {
        val grid = TimeSeriesGrid(range, now)
        val buckets = grid.bucketStarts

        val server = deployment.server?.resourceId ?: return DeploymentMetrics(range, buckets, emptyList())

        val context =
            MetricsQueryContext(
                server = server,
                of = """{server_resource_id="${server.id}"}""",
                window = "${maxOf(range.step, MIN_RATE_WINDOW).seconds}s",
            )

        val definitions = chartDefinitions(deployment)

        return DeploymentMetrics(
            range,
            buckets,
            definitions.map { it.execute(context, grid.start, buckets.last(), range.step, buckets) },
            markers(deployment, grid),
        )
    }

    private fun markers(
        deployment: DeploymentEntity,
        grid: TimeSeriesGrid,
    ): List<DeploymentMetricsMarker> =
        deploymentService
            .list(deployment.service.id, ResourcePermissions.tenantPermissions(deployment.service.resourceGroup.tenant.name))
            .filter { it.environment.id == deployment.environment.id }
            .filter { it.created >= grid.start && it.created < grid.end }
            .sortedBy { it.created }
            .map { DeploymentMetricsMarker(it.id, it.resourceId, it.version, it.created) }

    fun chartDefinitions(deployment: DeploymentEntity): List<MetricChartDefinition> =
        HostMetricCharts.chartsOf(serviceManagerRegistry.byType(deployment.service.type), configuration(deployment))

    private fun configuration(deployment: DeploymentEntity): Map<String, Any>? =
        serviceService.getConfiguration(
            deployment.service.id,
            ResourcePermissions.tenantPermissions(deployment.service.resourceGroup.tenant.name),
            deployment.version,
        )

    private fun MetricChartDefinition.execute(
        context: MetricsQueryContext,
        start: Instant,
        end: Instant,
        step: Duration,
        buckets: List<Instant>,
    ) = DeploymentMetricsChart(
        id,
        title,
        unit,
        lines(context).flatMap { line ->
            val answered = victoriaMetricsManager.queryRange(line.query, start, end, step).map { it.toLine(line, buckets) }
            if (line.label == null) answered else answered.sortedBy { it.label }
        },
    )

    private fun MetricSeries.toLine(
        line: MetricLineDefinition,
        buckets: List<Instant>,
    ): DeploymentMetricsLine {
        val byBucket = points.associate { it.timestamp.epochSecond to it.value }
        val label = line.name ?: line.label?.let { labels[it] } ?: labels.values.firstOrNull() ?: ""
        return DeploymentMetricsLine(label, buckets.map { byBucket[it.epochSecond] })
    }

    companion object {
        val MIN_RATE_WINDOW: Duration = Duration.ofMinutes(2)
    }
}
