package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsQueryContext
import de.solidblocks.cloud.controller.service.model.MetricsUnit
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.detachedHealth
import de.solidblocks.cloud.model.detachedStatus
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.victorialogs.MetricPoint
import de.solidblocks.victorialogs.MetricSeries
import de.solidblocks.victorialogs.VictoriaMetricsManager
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.Duration
import java.time.Instant
import java.util.UUID

class DeploymentMetricsServiceTest {
    private val manager = mock(VictoriaMetricsManager::class.java)

    private val registry = mock(ServiceManagerRegistry::class.java)

    private val service = DeploymentMetricsService(manager, registry)

    @Test
    fun `every chart is asked for on the window the range describes`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())

        val metrics = service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW)

        metrics.range shouldBe MetricsRange.LAST_24_HOURS
        metrics.buckets.size shouldBe MetricsRange.LAST_24_HOURS.buckets
        // the grid every chart shares, so the view renders one axis for all of them
        metrics.buckets.last() shouldBe NOW
        metrics.charts.map { it.id } shouldBe
            listOf(
                HostMetricCharts.CPU_CHART,
                HostMetricCharts.MEMORY_CHART,
                HostMetricCharts.DISK_CHART,
                HostMetricCharts.NETWORK_CHART,
            )

        val step = ArgumentCaptor.forClass(Duration::class.java)
        verify(manager, org.mockito.Mockito.atLeastOnce()).queryRange(
            anyString(),
            anyInstant(),
            anyInstant(),
            step.capture() ?: Duration.ZERO,
        )
        step.allValues.toSet() shouldBe setOf(MetricsRange.LAST_24_HOURS.step)
    }

    /** Every query names the machine, so one deployment's charts cannot draw another's readings. */
    @Test
    fun `every query is about this deployment's own machine`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())

        service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW)

        val query = ArgumentCaptor.forClass(String::class.java)
        verify(manager, org.mockito.Mockito.atLeastOnce()).queryRange(query.capture() ?: "", anyInstant(), anyInstant(), anyDuration())
        query.allValues.forEach { it shouldContain """server_resource_id="srv000000001"""" }
    }

    /**
     * A bucket the store answered nothing for stays a gap. A zero would say the machine was idle,
     * which is the opposite of what a machine that was down reports.
     */
    @Test
    fun `a bucket without a reading is a gap rather than a zero`() {
        val second = NOW.minus(MetricsRange.LAST_24_HOURS.step)
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration()))
            .thenReturn(listOf(MetricSeries(emptyMap(), listOf(MetricPoint(NOW, 12.5)))))

        val metrics = service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW)

        val line =
            metrics.charts
                .first { it.id == HostMetricCharts.CPU_CHART }
                .lines
                .single()
        line.values.last() shouldBe 12.5
        line.values[metrics.buckets.indexOf(second)].shouldBeNull()
        line.values.count { it != null } shouldBe 1
    }

    /** One line per filesystem: a full root disk and a full volume are different problems. */
    @Test
    fun `the disk chart carries a line per mountpoint, named by it`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(
            listOf(
                MetricSeries(mapOf("mountpoint" to "/storage/volume"), listOf(MetricPoint(NOW, 40.0))),
                MetricSeries(mapOf("mountpoint" to "/"), listOf(MetricPoint(NOW, 10.0))),
            ),
        )

        val disk =
            service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW).charts.first {
                it.id == HostMetricCharts.DISK_CHART
            }

        disk.lines.map { it.label } shouldBe listOf("/", "/storage/volume")
    }

    /**
     * What a type adds comes after the machine's own, and is asked for on the same window: the
     * manager states what its charts mean, and nothing about when or where they are read.
     */
    @Test
    fun `a type's own charts follow the machine's, over the window the service computed`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())
        val contributor = mock(ServiceManager::class.java)
        val captured =
            java.util.concurrent.atomic
                .AtomicReference<MetricsQueryContext>()
        `when`(registry.byType("java-spring")).thenReturn(contributor)
        `when`(contributor.metricCharts()).thenReturn(
            listOf(
                MetricChartDefinition("connections", "Connections", MetricsUnit.count) { context ->
                    captured.set(context)
                    listOf(MetricLineDefinition("q", name = "all"))
                },
            ),
        )

        val metrics = service.metrics(deployment(), MetricsRange.LAST_15_MINUTES, NOW)

        metrics.charts.map { it.id } shouldBe
            listOf(
                HostMetricCharts.CPU_CHART,
                HostMetricCharts.MEMORY_CHART,
                HostMetricCharts.DISK_CHART,
                HostMetricCharts.NETWORK_CHART,
                "connections",
            )
        metrics.charts.last().title shouldBe "Connections"

        val context = captured.get()
        context.server.id shouldBe "srv000000001"
        context.of shouldBe """{server_resource_id="srv000000001"}"""
        // the shortest window's buckets are narrower than the floor a rate is read over
        context.window shouldBe "${DeploymentMetricsService.MIN_RATE_WINDOW.seconds}s"
    }

    /** A service of a type this controller no longer knows still gets the machine's charts. */
    @Test
    fun `a type nothing is registered for adds nothing`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())
        `when`(registry.byType(anyString())).thenReturn(null)

        service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW).charts shouldHaveSize 4
    }

    /** A deployment that never got a machine has nothing to report, and nothing to ask about. */
    @Test
    fun `a deployment without a server reports no charts and asks nothing`() {
        val metrics = service.metrics(deployment(server = null), MetricsRange.LAST_7_DAYS, NOW)

        metrics.charts.shouldBeEmpty()
        metrics.buckets.size shouldBe MetricsRange.LAST_7_DAYS.buckets
        verify(manager, never()).queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())
    }

    /** Mockito's matchers answer null, which a non-null kotlin parameter refuses; the repo's idiom. */
    private fun anyInstant(): Instant = any(Instant::class.java) ?: NOW

    private fun anyDuration(): Duration = any(Duration::class.java) ?: Duration.ZERO

    private fun deployment(server: ServerEntityReference? = SERVER): DeploymentEntity {
        val tenant =
            TenantEntityReference(TenantId(UUID.randomUUID()), TenantResourceId("tenant000001"), TenantName("acme"), LogsAccountId(42))
        val resourceGroup =
            ResourceGroupEntityReference(
                ResourceGroupId(UUID.randomUUID()),
                ResourceGroupResourceId("group0000001"),
                ResourceGroupName("default"),
                tenant,
            )
        return DeploymentEntity(
            id = DeploymentId(UUID.randomUUID()),
            resourceId = DeploymentResourceId("dep000000001"),
            service =
                ServiceEntityReference(
                    ServiceId(UUID.randomUUID()),
                    ServiceResourceId("service00001"),
                    ServiceName("app"),
                    "java-spring",
                    0,
                    resourceGroup,
                ),
            server = server,
            version = 1,
            supersededBy = null,
            environment =
                EnvironmentEntityReference(
                    EnvironmentId(UUID.randomUUID()),
                    EnvironmentResourceId("env000000001"),
                    EnvironmentName("default"),
                    tenant,
                    LogsProjectId(7),
                ),
            created = NOW,
            health = detachedHealth(timestamp = NOW),
            status = detachedStatus(DeploymentStatus.ok, timestamp = NOW),
        )
    }

    companion object {
        private val NOW = Instant.parse("2026-08-25T09:30:00Z")

        private val CONTEXT = MetricsQueryContext(ServerResourceId("srv000000001"), "{}", "120s")

        private val SERVER =
            ServerEntityReference(ServerId(UUID.randomUUID()), ServerResourceId("srv000000001"), ServerName("app-0"))
    }
}
