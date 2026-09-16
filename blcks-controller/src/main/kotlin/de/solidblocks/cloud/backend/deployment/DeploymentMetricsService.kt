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

/** One chart of a deployment's machine: what it measures, and a line per thing measured. */
data class DeploymentMetricsChart(
    val id: String,
    val title: String,
    val unit: MetricsUnit,
    val lines: List<DeploymentMetricsLine>,
)

/** One line: what it is about - a mountpoint, a database - and a value per bucket, gaps as null. */
data class DeploymentMetricsLine(
    val label: String,
    val values: List<Double?>,
)

/**
 * A rollout that fell inside the window: what the console draws as a marker across every chart.
 * [at] is when the deployment was made - the moment the tenant asked for it, which is what a
 * deployment records; the apply that follows takes a while and is not a single instant.
 */
data class DeploymentMetricsMarker(
    val id: DeploymentId,
    val resourceId: DeploymentResourceId,
    val version: Int,
    val at: Instant,
)

/**
 * The charts of one deployment over one window, on the grid every chart shares. [buckets] are
 * bucket starts aligned to the epoch, the same grid a page's metrics use. [markers] are the
 * rollouts of the pair inside the window, oldest first.
 */
data class DeploymentMetrics(
    val range: MetricsRange,
    val buckets: List<Instant>,
    val charts: List<DeploymentMetricsChart>,
    val markers: List<DeploymentMetricsMarker> = emptyList(),
)

/**
 * What the server of a deployment is doing: how hot, how full, how busy, plus whatever the service
 * type adds through [ServiceManager.metricCharts].
 *
 * The readings come from the server's shipper (see the `vector_service` role), so a deployment
 * whose server predates it answers empty charts rather than an error.
 *
 * Every chart is asked for on the same [TimeSeriesGrid], so the buckets line up and the view
 * renders one axis for all of them.
 */
@Service
class DeploymentMetricsService(
    private val victoriaMetricsManager: VictoriaMetricsManager,
    // lazy: the registry holds the managers, and a manager reaches back into the services it
    // is registered beside
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
    @param:Lazy private val serviceService: ServiceService,
    // lazy like the others: the deployment service reaches the registry too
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
                // A rate is computed over the bucket it belongs to, but never over less than
                // MIN_RATE_WINDOW: a rate needs two samples inside its window, and the shortest
                // windows have buckets as narrow as the interval the shipper samples at - one of
                // those can hold a single sample, which answers nothing rather than a low number.
                window = "${maxOf(range.step, MIN_RATE_WINDOW).seconds}s",
            )

        val definitions = chartDefinitions(deployment)

        // the store answers a point per step from the start, so asked up to the last bucket's start
        // its points fall on the grid's buckets exactly; the grid's end is the exclusive one after
        return DeploymentMetrics(
            range,
            buckets,
            definitions.map { it.execute(context, grid.start, buckets.last(), range.step, buckets) },
            markers(deployment, grid),
        )
    }

    /**
     * The rollouts of this deployment's service into its environment that were made inside the
     * window, oldest first, the deployment itself among them. The readings are the server's, and
     * the server outlives a rollout, so a chart of this machine spans every deployment of the pair
     * - and a step in a reading is explained by the rollout that made it.
     *
     * Read through the tenant's own permissions: what the console lists as the service's history
     * is what it may see here.
     */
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

    /**
     * The charts this deployment's tab has: the machine's, then whatever its type adds for the
     * configuration the deployment runs.
     *
     * Read by the config endpoint and by [metrics] alike, so the console is never told about a
     * chart the data path does not answer. A type no manager is registered for - one this
     * controller no longer knows - keeps the machine's charts rather than failing the tab.
     */
    fun chartDefinitions(deployment: DeploymentEntity): List<MetricChartDefinition> =
        HostMetricCharts.chartsOf(serviceManagerRegistry.byType(deployment.service.type), configuration(deployment))

    /**
     * The configuration this deployment runs, at the version it pinned rather than the service's
     * current one: the charts say what this machine reports, and a setting changed after the last
     * deploy has not reached it. Null for a service that answers none, which asks the type what it
     * offers in general.
     */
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
            // a query named by a label answers a line per thing it found, in whatever order the
            // store listed them - sorted here so a chart's lines, and with them their colours,
            // stay put between two reads. A line the definition named keeps the place it was
            // declared in.
            if (line.label == null) answered else answered.sortedBy { it.label }
        },
    )

    /**
     * A series on the shared grid. A point is filed under the bucket it falls in, and a bucket the
     * store answered nothing for stays null: a gap means the server was down or not yet shipping,
     * which a zero would misreport as idle.
     */
    private fun MetricSeries.toLine(
        line: MetricLineDefinition,
        buckets: List<Instant>,
    ): DeploymentMetricsLine {
        val byBucket = points.associate { it.timestamp.epochSecond to it.value }
        val label = line.name ?: line.label?.let { labels[it] } ?: labels.values.firstOrNull() ?: ""
        return DeploymentMetricsLine(label, buckets.map { byBucket[it.epochSecond] })
    }

    companion object {
        /**
         * Shortest window a rate is computed over: four samples at the `vector_service` default
         * interval, so a counter still has something to differentiate on the 15 minute view. Where
         * the buckets are wider, the window is the bucket.
         */
        val MIN_RATE_WINDOW: Duration = Duration.ofMinutes(2)
    }
}
