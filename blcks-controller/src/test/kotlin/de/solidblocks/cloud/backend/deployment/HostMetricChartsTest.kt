package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricsUnit
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * One answer to "which charts does a type's tab have", read by the config endpoint and the data
 * path alike - so the two cannot disagree about what a deployment shows.
 */
class HostMetricChartsTest {
    private val own = listOf(MetricChartDefinition("connections", "Connections", MetricsUnit.count) { emptyList() })

    @Test
    fun `a type that runs on a machine has the machine's charts, then its own`() {
        val manager = mock(ServiceManager::class.java)
        `when`(manager.requiresServer).thenReturn(true)
        `when`(manager.metricCharts(null)).thenReturn(own)

        HostMetricCharts.chartsOf(manager).map { it.id } shouldBe
            listOf(
                HostMetricCharts.CPU_CHART,
                HostMetricCharts.MEMORY_CHART,
                HostMetricCharts.DISK_CHART,
                HostMetricCharts.NETWORK_CHART,
                "connections",
            )
    }

    /** No machine, no readings of one: the charts would be advertised and never filled. */
    @Test
    fun `a type that runs on no server has only its own charts`() {
        val manager = mock(ServiceManager::class.java)
        `when`(manager.requiresServer).thenReturn(false)
        `when`(manager.metricCharts(null)).thenReturn(own)

        HostMetricCharts.chartsOf(manager).map { it.id } shouldBe listOf("connections")
    }

    /** A type this controller no longer knows still ran on a machine, and that machine still reports. */
    @Test
    fun `a type nothing is registered for keeps the machine's charts`() {
        HostMetricCharts.chartsOf(null) shouldBe HostMetricCharts.charts
    }

    /**
     * The deployment's own configuration decides, so a type that only reports something once it
     * was turned on is asked about the deployment in hand rather than about the type.
     */
    @Test
    fun `the configuration of a deployment reaches the type`() {
        val configuration = mapOf<String, Any>("metrics" to "jmx_exporter")
        val manager = mock(ServiceManager::class.java)
        `when`(manager.requiresServer).thenReturn(true)
        `when`(manager.metricCharts(configuration)).thenReturn(own)

        HostMetricCharts.chartsOf(manager, configuration).map { it.id } shouldContain "connections"
        // the same type, asked with no deployment in hand, reports what it offers in general
        HostMetricCharts.chartsOf(manager).map { it.id } shouldBe HostMetricCharts.charts.map { it.id }
    }
}
