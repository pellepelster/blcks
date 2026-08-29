package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsUnit

/**
 * What every machine reports, whatever runs on it: how hot, how full, how busy. Read both by the
 * tab's data path and by the config endpoint that says which charts a type's tab has, so the two
 * cannot disagree about what a deployment shows.
 */
object HostMetricCharts {
    const val CPU_CHART = "cpu"
    const val MEMORY_CHART = "memory"
    const val DISK_CHART = "disk"
    const val NETWORK_CHART = "network"

    const val USED_LINE = "used"
    const val RECEIVE_LINE = "received"
    const val TRANSMIT_LINE = "transmitted"

    /** What `host_metrics` calls the filesystem a reading is about. */
    const val MOUNTPOINT_LABEL = "mountpoint"

    val charts =
        listOf(
            MetricChartDefinition(CPU_CHART, "CPU used", MetricsUnit.percent, MetricChartStyle.line) { context ->
                // what the machine was not idle for, which is what "busy" means for a cpu
                listOf(
                    MetricLineDefinition(
                        """100 * (1 - avg(rate(host_cpu_seconds_total{server_resource_id="${context.server.id}",""" +
                            """mode="idle"}[${context.window}])))""",
                        name = USED_LINE,
                    ),
                )
            },
            MetricChartDefinition(MEMORY_CHART, "Memory used", MetricsUnit.percent, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(
                        """100 * (1 - host_memory_available_bytes${context.of} / host_memory_total_bytes${context.of})""",
                        name = USED_LINE,
                    ),
                )
            },
            MetricChartDefinition(DISK_CHART, "Disk used", MetricsUnit.percent, MetricChartStyle.line) { context ->
                // one line per filesystem: the root disk filling up and the volume filling up are
                // different problems with different answers
                listOf(
                    MetricLineDefinition(
                        """100 * (1 - host_filesystem_free_bytes${context.of} / host_filesystem_total_bytes${context.of})""",
                        label = MOUNTPOINT_LABEL,
                    ),
                )
            },
            MetricChartDefinition(NETWORK_CHART, "Network throughput", MetricsUnit.bytes_per_second, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(
                        """sum(rate(host_network_receive_bytes_total${context.of}[${context.window}]))""",
                        name = RECEIVE_LINE,
                    ),
                    MetricLineDefinition(
                        """sum(rate(host_network_transmit_bytes_total${context.of}[${context.window}]))""",
                        name = TRANSMIT_LINE,
                    ),
                )
            },
        )
}
