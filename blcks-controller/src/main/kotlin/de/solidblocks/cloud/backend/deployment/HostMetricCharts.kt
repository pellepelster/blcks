package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsUnit

object HostMetricCharts {
    const val CPU_CHART = "cpu"
    const val MEMORY_CHART = "memory"
    const val DISK_CHART = "disk"
    const val NETWORK_CHART = "network"

    const val USED_LINE = "used"
    const val BUFFERS_LINE = "buffers"
    const val CACHED_LINE = "cached"
    const val RECEIVE_LINE = "received"
    const val TRANSMIT_LINE = "transmitted"

    const val MOUNTPOINT_LABEL = "mountpoint"

    const val MODE_LABEL = "mode"

    const val IDLE_MODE = "idle"

    fun chartsOf(
        manager: ServiceManager?,
        configuration: Map<String, Any>? = null,
    ): List<MetricChartDefinition> =
        (if (manager?.requiresServer != false) charts else emptyList()) + manager?.metricCharts(configuration).orEmpty()

    val charts =
        listOf(
            MetricChartDefinition(CPU_CHART, "CPU used", MetricsUnit.percent, MetricChartStyle.area) { context ->
                listOf(
                    MetricLineDefinition(
                        """100 * avg by (mode) (rate(host_cpu_seconds_total{server_resource_id="${context.server.id}",""" +
                            """mode!="$IDLE_MODE"}[${context.window}]))""",
                        label = MODE_LABEL,
                    ),
                )
            },
            MetricChartDefinition(MEMORY_CHART, "Memory used", MetricsUnit.percent, MetricChartStyle.area) { context ->
                listOf(
                    MetricLineDefinition(
                        """100 * avg(host_memory_used_bytes${context.of}) / avg(host_memory_total_bytes${context.of})""",
                        name = USED_LINE,
                    ),
                    MetricLineDefinition(
                        """100 * avg(host_memory_buffers_bytes${context.of}) / avg(host_memory_total_bytes${context.of})""",
                        name = BUFFERS_LINE,
                    ),
                    MetricLineDefinition(
                        """100 * avg(host_memory_cached_bytes${context.of}) / avg(host_memory_total_bytes${context.of})""",
                        name = CACHED_LINE,
                    ),
                )
            },
            MetricChartDefinition(DISK_CHART, "Disk used", MetricsUnit.percent, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(
                        """100 * (1 - avg by (mountpoint) (host_filesystem_free_bytes${context.of})""" +
                            """ / avg by (mountpoint) (host_filesystem_total_bytes${context.of}))""",
                        label = MOUNTPOINT_LABEL,
                    ),
                )
            },
            MetricChartDefinition(NETWORK_CHART, "Network throughput", MetricsUnit.bytes_per_second, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(
                        """sum(avg by (device) (rate(host_network_receive_bytes_total${context.of}[${context.window}])))""",
                        name = RECEIVE_LINE,
                    ),
                    MetricLineDefinition(
                        """sum(avg by (device) (rate(host_network_transmit_bytes_total${context.of}[${context.window}])))""",
                        name = TRANSMIT_LINE,
                    ),
                )
            },
        )
}
