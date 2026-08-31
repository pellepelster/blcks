package de.solidblocks.cloud.controller.service

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.deployment.HostMetricCharts
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.createPage
import de.solidblocks.cloud.controller.testsupport.seedOkStatus
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@BackendServiceTest
@DisableJobs
class ServicesControllerStatusTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val serviceLinkService: ServiceLinkService,
        private val serviceManagerRegistry: ServiceManagerRegistry,
        private val entityStatusService: EntityStatusService,
        private val entityHealthService: EntityHealthService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private val controller = ServicesController(serviceService, serviceLinkService, serviceManagerRegistry, entityStatusService)

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        @Test
        fun `getServiceStatus returns latest status and health for an owned service`() {
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "my-service")
            seedOkStatus(entityStatusService, entityHealthService, service, ServiceStatus.ok)

            val response = controller.status(tenantPrincipal(tenant), service.id.uuid)

            response.status shouldBe ServiceStatus.ok
            response.statusTone shouldBe StatusTone.ok
            response.health shouldBe HealthStatus.healthy.name
            response.statusTimestamp.shouldNotBeNull()
        }

        @Test
        fun `getServiceStatus defaults to unknown status and health for a fresh service`() {
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "my-service")

            val response = controller.status(tenantPrincipal(tenant), service.id.uuid)

            response.status shouldBe ServiceStatus.unknown
            response.statusTone shouldBe StatusTone.unknown
            response.health shouldBe HealthStatus.unknown.name
            response.statusTimestamp shouldBe null
        }

        @Test
        fun `getServiceStatus returns 404 for an unknown id`() {
            val tenant = provisionTenant()

            val exception =
                shouldThrow<ResponseStatusException> { controller.status(tenantPrincipal(tenant), UUID.randomUUID()) }
            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `getServiceStatus returns 404 for another tenant's service`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val service = createPage(serviceService, tenantA, "service-a")

            val exception =
                shouldThrow<ResponseStatusException> { controller.status(tenantPrincipal(tenantB), service.id.uuid) }
            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        /**
         * What a type's tab can show, before anything is drawn: the machine's charts, then the
         * type's own, and the windows it offers. The console renders both from this.
         */
        @Test
        fun `the metric config lists the machine's charts, then the type's, and its windows`() {
            val config = controller.metricsConfig(tenantPrincipal(provisionTenant()), PostgresqlStandaloneService.TYPE)

            config.charts.map { it.id } shouldBe
                listOf(
                    HostMetricCharts.CPU_CHART,
                    HostMetricCharts.MEMORY_CHART,
                    HostMetricCharts.DISK_CHART,
                    HostMetricCharts.NETWORK_CHART,
                    PostgresqlStandaloneService.CONNECTIONS_CHART,
                    PostgresqlStandaloneService.TRANSACTIONS_CHART,
                    PostgresqlStandaloneService.CACHE_CHART,
                    PostgresqlStandaloneService.IO_TIME_CHART,
                    PostgresqlStandaloneService.ROWS_CHART,
                    PostgresqlStandaloneService.DEADLOCKS_CHART,
                    PostgresqlStandaloneService.TEMP_FILES_CHART,
                )
            // named by the backend, which is where a chart's name lives now
            config.charts.first().title shouldBe "CPU used"
            // the modes a cpu spends its time in are parts of one whole, so they stack - and so
            // do the parts a machine's memory is divided into
            config.charts.first().style shouldBe MetricChartStyle.area
            config.charts
                .first { it.id == HostMetricCharts.MEMORY_CHART }
                .style shouldBe MetricChartStyle.area
            config.ranges.map { it.key } shouldBe MetricsRange.entries.map { it.key }
            config.ranges.first().label shouldBe MetricsRange.entries.first().label
        }

        @Test
        fun `a type nothing is registered for has no metric config`() {
            shouldThrow<ResponseStatusException> {
                controller.metricsConfig(tenantPrincipal(provisionTenant()), "not-a-type")
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
