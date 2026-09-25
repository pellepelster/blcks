package de.solidblocks.cloud.controller.service

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.deployment.HostMetricCharts
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.model.HEALTH_NOT_CHECKED
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.createPage
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.seedOkStatus
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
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
        private val deploymentService: DeploymentService,
        private val environmentService: EnvironmentService,
        private val environmentStatusService: ServiceEnvironmentStatusService,
    ) {
        private val controller =
            ServicesController(serviceService, serviceLinkService, serviceManagerRegistry, environmentStatusService)

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        /**
         * The readings are the deployment's, not the service's own: a service entity's status and
         * health are `ok` and `healthy` for every service, so answering them answers a constant.
         */
        @Test
        fun `getServiceStatus answers what the deployment of each environment reports`() {
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "my-service")
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            val deployment = deploymentService.create(service.id, environment.id, null, tenant.permissions)
            seedOkStatus(entityStatusService, entityHealthService, deployment, DeploymentStatus.idle)

            val response = controller.status(tenantPrincipal(tenant), service.id.uuid)

            val answered = response.environments.single()
            answered.environment.name shouldBe environment.name.name
            answered.deployment shouldBe deployment.id.uuid.toString()
            answered.version shouldBe deployment.version
            answered.status shouldBe DeploymentStatus.idle
            answered.statusTone shouldBe StatusTone.ok
            // a page takes no readings, so its row says that rather than reporting one
            answered.health shouldBe HEALTH_NOT_CHECKED
            answered.healthTimestamp.shouldNotBeNull()
            answered.statusTimestamp.shouldNotBeNull()
        }

        /**
         * A list answers what each of its services is doing from one read. The columns it used to
         * show were the service entity's own pair, which is `ok` and `healthy` for every service.
         */
        @Test
        fun `the service list carries what each service's environments report`() {
            val tenant = provisionTenant()
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            val deployed = createPage(serviceService, tenant, "deployed")
            val nowhere = createPage(serviceService, tenant, "nowhere")
            val deployment = deploymentService.create(deployed.id, environment.id, null, tenant.permissions)
            seedOkStatus(entityStatusService, entityHealthService, deployment, DeploymentStatus.idle)

            val listed = controller.list(tenantPrincipal(tenant)).items.associateBy { it.name }

            val answered = listed.getValue("deployed").environmentStatus.single()
            answered.environment.name shouldBe environment.name.name
            answered.deployment shouldBe deployment.id.uuid.toString()
            answered.status shouldBe DeploymentStatus.idle
            answered.health shouldBe HEALTH_NOT_CHECKED
            // a service that runs nowhere says so with an empty list rather than a green word
            listed.getValue("nowhere").environmentStatus.shouldBeEmpty()
        }

        @Test
        fun `the service list keeps the services whose name contains the name filter`() {
            val tenant = provisionTenant()
            createPage(serviceService, tenant, "shop")
            createPage(serviceService, tenant, "blog")

            controller.list(tenantPrincipal(tenant), name = " SHO ").items.map { it.name } shouldBe listOf("shop")
            controller.list(tenantPrincipal(tenant), name = " ").items shouldHaveSize 2
        }

        /** A service that runs nowhere has nothing to report, and says so with an empty list. */
        @Test
        fun `getServiceStatus answers nothing for a service that is deployed nowhere`() {
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "my-service")

            controller.status(tenantPrincipal(tenant), service.id.uuid).environments.shouldBeEmpty()
        }

        /**
         * A deployment that was superseded is history: its machine is gone and its jobs with it,
         * so its readings stand still while looking like an answer.
         */
        @Test
        fun `getServiceStatus leaves a superseded deployment out`() {
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "my-service")
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            val superseded = deploymentService.create(service.id, environment.id, null, tenant.permissions)
            // a redeployment of the running version is refused, so the second one pins a new one
            serviceService.update(service.id, mapOf("domains" to emptyList<Any>()), tenant.permissions)
            val current = deploymentService.create(service.id, environment.id, null, tenant.permissions)

            val answered = controller.status(tenantPrincipal(tenant), service.id.uuid).environments

            answered.map { it.deployment } shouldBe listOf(current.id.uuid.toString())
            answered.none { it.deployment == superseded.id.uuid.toString() } shouldBe true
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

        /**
         * A page is served out of its bucket through the ingress, so it has no server and none of
         * the server charts. Its tab reads the windows from here and draws its traffic from the
         * page's own metrics.
         */
        @Test
        fun `the metric config of a type that runs on no server lists no chart of a machine`() {
            val config = controller.metricsConfig(tenantPrincipal(provisionTenant()), PagesService.TYPE)

            config.charts.shouldBeEmpty()
            config.ranges.map { it.key } shouldBe MetricsRange.entries.map { it.key }
        }

        @Test
        fun `a type nothing is registered for has no metric config`() {
            shouldThrow<ResponseStatusException> {
                controller.metricsConfig(tenantPrincipal(provisionTenant()), "not-a-type")
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
