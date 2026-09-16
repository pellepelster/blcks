package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentInstanceId
import de.solidblocks.base.entities.DeploymentInstanceResourceId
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
import de.solidblocks.cloud.backend.deployment.model.toResponse
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsQueryContext
import de.solidblocks.cloud.controller.service.model.MetricsUnit
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentInstanceEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.detachedHealth
import de.solidblocks.cloud.model.detachedStatus
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.victorialogs.MetricPoint
import de.solidblocks.victorialogs.MetricSeries
import de.solidblocks.victorialogs.VictoriaMetricsManager
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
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
import java.time.temporal.ChronoUnit
import java.util.UUID

class DeploymentMetricsServiceTest {
    private val manager = mock(VictoriaMetricsManager::class.java)

    private val registry = mock(ServiceManagerRegistry::class.java)

    private val serviceService = mock(ServiceService::class.java)

    /** Answers no rollouts unless a test lists some: a window without a marker is the usual one. */
    private val deploymentService = mock(DeploymentService::class.java)

    private val service = DeploymentMetricsService(manager, registry, serviceService, deploymentService)

    @Test
    fun `every chart is asked for on the window the range describes`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())

        val metrics = service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW)

        metrics.range shouldBe MetricsRange.LAST_24_HOURS
        metrics.buckets.size shouldBe MetricsRange.LAST_24_HOURS.buckets
        // the grid every chart shares, so the view renders one axis for all of them: bucket
        // starts on step boundaries, the same grid a page's metrics are on
        metrics.buckets.last() shouldBe LAST_HOUR_BUCKET
        metrics.buckets.first() shouldBe LAST_HOUR_BUCKET.minus(Duration.ofHours(23))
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

    /**
     * The store answers a point per step from the start it was given, so asked from the first
     * bucket to the last its points fall on the grid exactly, and none falls in a bucket that has
     * not begun.
     */
    @Test
    fun `every chart is asked for from the first bucket's start to the last's`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())

        val metrics = service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW)

        val start = ArgumentCaptor.forClass(Instant::class.java)
        val end = ArgumentCaptor.forClass(Instant::class.java)
        verify(manager, org.mockito.Mockito.atLeastOnce()).queryRange(
            anyString(),
            start.capture() ?: NOW,
            end.capture() ?: NOW,
            anyDuration(),
        )
        start.allValues.toSet() shouldBe setOf(metrics.buckets.first())
        end.allValues.toSet() shouldBe setOf(metrics.buckets.last())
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
        val second = LAST_HOUR_BUCKET.minus(MetricsRange.LAST_24_HOURS.step)
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration()))
            .thenReturn(listOf(MetricSeries(emptyMap(), listOf(MetricPoint(LAST_HOUR_BUCKET, 12.5)))))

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
     * A machine at 40% is a different machine when that is `user` than when it is `iowait` or
     * `steal`, and only the breakdown says which.
     */
    @Test
    fun `the cpu chart carries a line per mode, named by it, stacked into what the machine is doing`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(
            listOf(
                MetricSeries(mapOf("mode" to "system"), listOf(MetricPoint(NOW, 4.0))),
                MetricSeries(mapOf("mode" to "user"), listOf(MetricPoint(NOW, 12.0))),
                MetricSeries(mapOf("mode" to "iowait"), listOf(MetricPoint(NOW, 1.0))),
            ),
        )

        val cpu =
            service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW).charts.first {
                it.id == HostMetricCharts.CPU_CHART
            }

        cpu.lines.map { it.label } shouldBe listOf("iowait", "system", "user")
    }

    /**
     * Idle is all but the whole of every reading, so a stack carrying it would be a flat band of
     * idle with the work invisible under it. What the stack does not reach is what was spare.
     */
    @Test
    fun `the cpu breakdown leaves out the mode a machine is in when it does nothing`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())

        service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW)

        val query = ArgumentCaptor.forClass(String::class.java)
        verify(manager, org.mockito.Mockito.atLeastOnce()).queryRange(query.capture() ?: "", anyInstant(), anyInstant(), anyDuration())
        val cpu = query.allValues.first { it.contains("host_cpu_seconds_total") }
        cpu shouldContain """mode!="idle""""
        // averaged over the cores, as the single busy line it replaced was, so the two read alike
        cpu shouldContain "avg by (mode)"
    }

    /**
     * What a process holds is a different problem from what the kernel caches for it, and the cache
     * is given back on demand, so the two are separate bands rather than one "used" line.
     */
    @Test
    fun `the memory chart carries a band per part, in the order they stack`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(
            listOf(MetricSeries(emptyMap(), listOf(MetricPoint(NOW, 20.0)))),
        )

        val memory =
            service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW).charts.first {
                it.id == HostMetricCharts.MEMORY_CHART
            }

        // named here rather than by a label: the parts are a fixed set, and naming them is also
        // what fixes the order they stack in
        memory.lines.map { it.label } shouldBe listOf("used", "buffers", "cached")
    }

    /**
     * procfs defines used as the total minus free, buffers and cached, so the three are shares of
     * one whole. Shmem is already inside Cached, so a band for it would count the same pages twice.
     */
    @Test
    fun `every memory band is a share of the machine's total`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())

        service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW)

        val query = ArgumentCaptor.forClass(String::class.java)
        verify(manager, org.mockito.Mockito.atLeastOnce()).queryRange(query.capture() ?: "", anyInstant(), anyInstant(), anyDuration())
        val memory = query.allValues.filter { it.contains("host_memory_") }
        memory.map { it.substringAfter("avg(").substringBefore("{") } shouldBe
            listOf("host_memory_used_bytes", "host_memory_buffers_bytes", "host_memory_cached_bytes")
        memory.forEach { it shouldContain "/ avg(host_memory_total_bytes" }
        memory.none { it.contains("host_memory_shared_bytes") } shouldBe true
    }

    /**
     * The shipper labels every reading with the deployment that installed it, so a server carries
     * one series per deployment it has run. A query that does not aggregate answers a window
     * spanning a redeployment twice.
     */
    @Test
    fun `every machine query aggregates away the deployment a reading was labelled with`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())

        service.metrics(deployment(), MetricsRange.LAST_24_HOURS, NOW)

        val query = ArgumentCaptor.forClass(String::class.java)
        verify(manager, org.mockito.Mockito.atLeastOnce()).queryRange(query.capture() ?: "", anyInstant(), anyInstant(), anyDuration())
        query.allValues.forEach { it shouldContain "avg" }
        // what identifies a reading is the machine and, where there is more than one of a thing,
        // which one - never which deployment happened to be current
        query.allValues.forEach { it shouldNotContain "deployment_resource_id" }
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
        `when`(contributor.requiresServer).thenReturn(true)
        // whatever configuration is read: this is about where a type's charts land and on which
        // window, not about what turns them on
        `when`(contributor.metricCharts(anyConfiguration())).thenReturn(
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

    /**
     * The readings are the server's, and the server outlives a rollout, so a chart of this machine
     * spans every deployment of the pair: each one made inside the window is a marker, the
     * deployment the tab is about included, in the order they were made.
     */
    @Test
    fun `every rollout of the pair made inside the window is a marker, oldest first`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())
        val current = deployment().copy(version = 3, created = NOW.minus(Duration.ofHours(2)))
        val earlier = rollout(current, version = 2, created = NOW.minus(Duration.ofHours(20)))
        val later = rollout(current, version = 4, created = NOW.minus(Duration.ofMinutes(5)))
        `when`(deploymentService.list(anyServiceId(), anyPermissions())).thenReturn(listOf(later, earlier, current))

        val markers = service.metrics(current, MetricsRange.LAST_24_HOURS, NOW).markers

        markers.map { it.version } shouldBe listOf(2, 3, 4)
        markers.map { it.id } shouldBe listOf(earlier.id, current.id, later.id)
        markers[1].resourceId shouldBe current.resourceId
        markers[1].at shouldBe current.created
    }

    /**
     * A rollout before the window's first bucket has nothing on the chart to mark, and one into
     * another environment ran on another machine: neither explains a reading here.
     */
    @Test
    fun `a rollout before the window, or into another environment, is no marker`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())
        val current = deployment().copy(created = NOW.minus(Duration.ofHours(1)))
        val beforeWindow = rollout(current, version = 0, created = NOW.minus(Duration.ofDays(2)))
        val elsewhere =
            rollout(current, version = 2, created = NOW.minus(Duration.ofMinutes(30))).copy(
                environment =
                    EnvironmentEntityReference(
                        EnvironmentId(UUID.randomUUID()),
                        EnvironmentResourceId("env000000002"),
                        EnvironmentName("staging"),
                        current.environment.tenant,
                        LogsProjectId(8),
                    ),
            )
        `when`(deploymentService.list(anyServiceId(), anyPermissions())).thenReturn(listOf(beforeWindow, current, elsewhere))

        val markers = service.metrics(current, MetricsRange.LAST_24_HOURS, NOW).markers

        markers.map { it.id } shouldBe listOf(current.id)
    }

    /** A window nobody deployed in answers an empty list, which the console draws as no line at all. */
    @Test
    fun `a window without a rollout carries no marker`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())
        val current = deployment().copy(created = NOW.minus(Duration.ofDays(3)))
        `when`(deploymentService.list(anyServiceId(), anyPermissions())).thenReturn(listOf(current))

        service.metrics(current, MetricsRange.LAST_24_HOURS, NOW).markers.shouldBeEmpty()
    }

    @Test
    fun `the response names a marker by its ids, version and moment`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())
        val current = deployment().copy(version = 5, created = NOW.minus(Duration.ofHours(1)))
        `when`(deploymentService.list(anyServiceId(), anyPermissions())).thenReturn(listOf(current))

        val response = service.metrics(current, MetricsRange.LAST_24_HOURS, NOW).toResponse()

        response.markers shouldHaveSize 1
        response.markers.single().id shouldBe current.id.uuid.toString()
        response.markers.single().resourceId shouldBe current.resourceId.id
        response.markers.single().version shouldBe 5
        response.markers.single().at shouldBe current.created
    }

    /** Another rollout of the same pair: same service and environment, its own id. */
    private fun rollout(
        of: DeploymentEntity,
        version: Int,
        created: Instant,
    ): DeploymentEntity =
        of.copy(
            id = DeploymentId(UUID.randomUUID()),
            resourceId = DeploymentResourceId("dep00000000$version"),
            version = version,
            created = created,
        )

    /**
     * A type can report something only when the deployment was set up for it, so the charts are
     * asked for with the configuration that deployment pinned rather than with the type alone.
     */
    @Test
    fun `the configuration the deployment runs reaches the type`() {
        `when`(manager.queryRange(anyString(), anyInstant(), anyInstant(), anyDuration())).thenReturn(emptyList())
        val configuration = mapOf<String, Any>("metrics" to "jmx_exporter")
        `when`(serviceService.getConfiguration(anyServiceId(), anyPermissions(), anyVersion())).thenReturn(configuration)

        val contributor = mock(ServiceManager::class.java)
        `when`(registry.byType("java-spring")).thenReturn(contributor)
        `when`(contributor.requiresServer).thenReturn(true)
        `when`(contributor.metricCharts(configuration)).thenReturn(
            listOf(MetricChartDefinition("jvm", "Heap memory", MetricsUnit.bytes) { listOf(MetricLineDefinition("q", name = "used")) }),
        )

        val metrics = service.metrics(deployment(), MetricsRange.LAST_15_MINUTES, NOW)

        metrics.charts.map { it.id }.last() shouldBe "jvm"
    }

    /**
     * A configuration of any shape, null included. Mockito answers an empty map rather than null
     * for a method that returns one, so a stub naming `null` would not match what the service
     * reads out of the mocked repository.
     */
    private fun anyConfiguration(): Map<String, Any>? = any()

    private fun anyServiceId(): ServiceId = any(ServiceId::class.java) ?: ServiceId(UUID.randomUUID())

    private fun anyPermissions(): ResourcePermissions = any(ResourcePermissions::class.java) ?: ResourcePermissions.adminPermissions()

    /** The pinned version, which is nullable on the way in, so a plain matcher does. */
    private fun anyVersion(): Int? = any()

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
            instances =
                listOfNotNull(
                    server?.let {
                        DeploymentInstanceEntity(
                            id = DeploymentInstanceId(UUID.randomUUID()),
                            resourceId = DeploymentInstanceResourceId("depinst00001"),
                            deployment =
                                DeploymentEntityReference(
                                    DeploymentId(UUID.randomUUID()),
                                    DeploymentResourceId("dep000000001"),
                                ),
                            server = it,
                            role = "default",
                            index = 0,
                            created = NOW,
                            updated = null,
                        )
                    },
                ),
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
            deletionRequested = null,
            deleted = null,
            health = detachedHealth(timestamp = NOW),
            status = detachedStatus(DeploymentStatus.idle, timestamp = NOW),
        )
    }

    companion object {
        private val NOW = Instant.parse("2026-08-25T09:30:00Z")

        /** The start of the hour [NOW] falls in: the last bucket of the day view, which is on the hour. */
        private val LAST_HOUR_BUCKET: Instant = NOW.truncatedTo(ChronoUnit.HOURS)

        private val CONTEXT = MetricsQueryContext(ServerResourceId("srv000000001"), "{}", "120s")

        private val SERVER =
            ServerEntityReference(ServerId(UUID.randomUUID()), ServerResourceId("srv000000001"), ServerName("app-0"))
    }
}
