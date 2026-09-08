package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsUnit

/**
 * What every server reports, whatever runs on it: how hot, how full, how busy. Read by the tab's
 * data path and by the config endpoint alike, so the two cannot disagree.
 *
 * Every query aggregates, even for a single server. The shipper labels each reading with the
 * deployment that installed it, so a server carries one series per deployment it has run, and a
 * window spanning a redeployment would answer twice. A reading is identified here by the server
 * and, where there is more than one of a thing, its mountpoint, mode or device.
 */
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

    /** What `host_metrics` calls the filesystem a reading is about. */
    const val MOUNTPOINT_LABEL = "mountpoint"

    /** What `host_metrics` calls the state a cpu spent its time in. */
    const val MODE_LABEL = "mode"

    /**
     * The mode a cpu is in when it is doing nothing, left out of the breakdown: it is nearly the
     * whole of every reading and would hide the work under it. The chart is pinned to 100%, so
     * what the stack does not reach is what the server had spare.
     */
    const val IDLE_MODE = "idle"

    /**
     * The charts a type's tab has: the server's, then the type's own. A type without a server of
     * its own - `pages`, served out of its bucket - reports none, so the server charts are left
     * out rather than advertised and never filled. Read by the config endpoint and the data path
     * alike, so the two cannot disagree.
     *
     * A null [manager] is a type this controller no longer knows; its deployment still ran on a
     * server whose readings are worth a look.
     *
     * [configuration] is the configuration of the deployment the charts are read for, or null to
     * ask what the type offers in general. A type that only reports something when it was turned
     * on - the JVM readings of a java service - answers by it.
     */
    fun chartsOf(
        manager: ServiceManager?,
        configuration: Map<String, Any>? = null,
    ): List<MetricChartDefinition> =
        (if (manager?.requiresServer != false) charts else emptyList()) + manager?.metricCharts(configuration).orEmpty()

    val charts =
        listOf(
            MetricChartDefinition(CPU_CHART, "CPU used", MetricsUnit.percent, MetricChartStyle.area) { context ->
                // One line per mode rather than one "busy" line: 40% of `user` is not 40% of
                // `iowait` or `steal`. `avg by (mode)` averages over the server's cores and over
                // the deployments the same reading arrived under, so the modes add up to one cpu.
                listOf(
                    MetricLineDefinition(
                        """100 * avg by (mode) (rate(host_cpu_seconds_total{server_resource_id="${context.server.id}",""" +
                            """mode!="$IDLE_MODE"}[${context.window}]))""",
                        label = MODE_LABEL,
                    ),
                )
            },
            MetricChartDefinition(MEMORY_CHART, "Memory used", MetricsUnit.percent, MetricChartStyle.area) { context ->
                // Where the memory went rather than how much is spoken for: what a process holds
                // is a different problem from what the kernel caches, which is given back on
                // demand. procfs defines used as the total minus free, buffers and cached, so the
                // three stack into everything but free.
                //
                // Not `shared`: Shmem is already inside Cached. `active` is a part of used.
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
                // one line per filesystem: the root disk filling up and the volume filling up are
                // different problems with different answers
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
