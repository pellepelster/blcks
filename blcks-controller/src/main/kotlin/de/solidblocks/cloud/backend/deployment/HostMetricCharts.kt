package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsUnit

/**
 * What every machine reports, whatever runs on it: how hot, how full, how busy. Read both by the
 * tab's data path and by the config endpoint that says which charts a type's tab has, so the two
 * cannot disagree about what a deployment shows.
 *
 * Every query aggregates, even the ones asking about a single machine. The shipper labels each
 * reading with the deployment that installed it, so a machine carries one series per deployment
 * it has ever run - the same reading under a label that changed. Left alone, a window spanning a
 * redeployment answers twice: two lines for one filesystem, or, where the lines are stacked,
 * every part counted twice for as long as both reported. What identifies a reading here is the
 * machine and, where there is more than one of a thing, its mountpoint, mode or device - never
 * which deployment happened to be current.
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
     * The mode a cpu is in when it is doing nothing, left out of the breakdown: it is all but the
     * whole of every reading, and a stack of the modes beside it would be a flat band of idle
     * with the work invisible under it. The chart is pinned to 100% instead, so what the stack
     * does not reach is what the machine had spare.
     */
    const val IDLE_MODE = "idle"

    /**
     * The charts a type's tab has: the machine's, then the type's own. A type that runs on no
     * server of its own - `pages`, served out of its bucket through the ingress - has no machine
     * to report, so the machine's charts are left out rather than advertised as four charts
     * nothing will ever fill. Read by the config endpoint and by the data path alike, so what a
     * tab is told it has and what it is answered cannot disagree.
     *
     * A null [manager] is a type this controller no longer knows; its deployment still ran on a
     * machine, and that machine's readings are still worth a look.
     */
    fun chartsOf(manager: ServiceManager?): List<MetricChartDefinition> =
        (if (manager?.requiresServer != false) charts else emptyList()) + manager?.metricCharts().orEmpty()

    val charts =
        listOf(
            MetricChartDefinition(CPU_CHART, "CPU used", MetricsUnit.percent, MetricChartStyle.area) { context ->
                // One line per mode rather than one "busy" line: a machine at 40% is a different
                // machine when that is `user` than when it is `iowait` or `steal`, and only the
                // breakdown says which. Averaged over the cores, as a single busy line was, so
                // the modes add up to what one cpu of the machine is doing and the two read the
                // same way.
                // `avg by (mode)` averages over the machine's cores, and over the deployments the
                // same reading arrived under - one line per mode, whatever else labels it
                listOf(
                    MetricLineDefinition(
                        """100 * avg by (mode) (rate(host_cpu_seconds_total{server_resource_id="${context.server.id}",""" +
                            """mode!="$IDLE_MODE"}[${context.window}]))""",
                        label = MODE_LABEL,
                    ),
                )
            },
            MetricChartDefinition(MEMORY_CHART, "Memory used", MetricsUnit.percent, MetricChartStyle.area) { context ->
                // Where the memory went rather than how much of it is spoken for: what a process
                // holds is a different problem from what the kernel is caching for it, and the
                // cache is given back the moment anything asks. procfs defines used as what is
                // left when free, buffers and cached are taken off the total, so the three stack
                // into everything but free - which is the gap above them.
                //
                // Not `shared`: Shmem is already inside Cached, and a band for it would count the
                // same pages twice. `active` is a part of used, for the same reason.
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
