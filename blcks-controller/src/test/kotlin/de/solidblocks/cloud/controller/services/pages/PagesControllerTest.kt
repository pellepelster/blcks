package de.solidblocks.cloud.controller.services.pages

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceEnvironmentStatusService
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.services.pages.model.CreatePageRequest
import de.solidblocks.cloud.controller.services.pages.model.PageDomainRequest
import de.solidblocks.cloud.controller.services.pages.model.UpdatePageRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.deployPage
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.seedOkStatus
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@BackendServiceTest
@DisableJobs
class PagesControllerTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val entityStatusService: EntityStatusService,
        private val caddyProxyManager: CaddyProxyManager,
        private val entityHealthService: EntityHealthService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val serviceManagerRegistry: ServiceManagerRegistry,
        private val pagesService: PagesService,
        private val domainService: DomainService,
        private val environmentService: EnvironmentService,
        private val deploymentService: DeploymentService,
        private val pageMetricsService: PageMetricsService,
        private val environmentStatusService: ServiceEnvironmentStatusService,
        private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    ) {
        private val controller =
            PagesController(
                serviceService,
                serviceManagerRegistry,
                caddyProxyManager,
                pagesService,
                domainService,
                environmentService,
                deploymentService,
                pageMetricsService,
                SolidblocksBaseConfiguration(
                    sslDisable = true,
                ),
                environmentStatusService,
            )

        /** A domain the tenant has proven, which is the only kind a page can serve. */
        private fun verifiedDomain(
            tenant: TenantId,
            name: String,
        ) = domainService.verifyAsAdmin(domainService.create(tenant, name, adminPermissions()).id, adminPermissions())!!

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        @Test
        fun `list returns page services with their latest status and health`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "with-status", emptyMap(), tenant.permissions)
            serviceService.create(tenant.id, "pages", "without-status", emptyMap(), tenant.permissions)
            seedOkStatus(entityStatusService, entityHealthService, page, ServiceStatus.idle)
            // the keys come with the deployment, so the page has to run somewhere to have any
            val serviceEnvironment =
                deployPage(deploymentService, environmentService, serviceEnvironmentsRepository, tenant, page)

            val response = controller.list(tenantPrincipal(tenant)).items
            val pages = response.associateBy { it.name }

            pages.keys shouldBe setOf("with-status", "without-status")
            pages["with-status"]!!.status shouldBe ServiceStatus.idle
            pages["with-status"]!!.health shouldBe "healthy"
            pages["with-status"]!!.environmentStatus.map { it.environment.name } shouldBe
                listOf(ModelConstants.DEFAULT_ENVIRONMENT_NAME)
            pages["without-status"]!!.status shouldBe ServiceStatus.unknown
            pages["without-status"]!!.health shouldBe "unknown"
            // the publish keys are for the credentials endpoint alone: a list never carries a
            // secret, checked on the wire format so a field added later cannot bring one back
            val credentials = pagesService.credentials(serviceEnvironment.id)!!
            val json = jacksonObjectMapper().findAndRegisterModules().writeValueAsString(response)
            json shouldNotContain credentials.accessKey
            json shouldNotContain credentials.secretKey
        }

        /**
         * The publish coordinates a client needs, one bucket per environment - and no keys: those
         * come from the credentials endpoint alone, checked on the wire format.
         */
        @Test
        fun `get returns the page with its publish coordinates and no keys`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "published", emptyMap(), tenant.permissions)
            // the keys come with the deployment, so the page has to run somewhere to have any
            val serviceEnvironment =
                deployPage(deploymentService, environmentService, serviceEnvironmentsRepository, tenant, page)

            val response = controller.get(tenantPrincipal(tenant), page.id.uuid)

            response.environments.map { it.bucket } shouldBe
                listOf("${tenant.name.name}-${ModelConstants.DEFAULT_ENVIRONMENT_NAME}-published")
            response.environments.map { it.deployed } shouldBe listOf(true)
            response.s3Endpoint shouldBe caddyProxyManager.s3Endpoint
            val credentials = pagesService.credentials(serviceEnvironment.id)!!
            val json = jacksonObjectMapper().findAndRegisterModules().writeValueAsString(response)
            json shouldNotContain credentials.accessKey
            json shouldNotContain credentials.secretKey
        }

        @Test
        fun `credentials answers the publish keys of every environment`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "keyed", emptyMap(), tenant.permissions)
            val serviceEnvironment =
                deployPage(deploymentService, environmentService, serviceEnvironmentsRepository, tenant, page)

            val response = controller.credentials(tenantPrincipal(tenant), page.id.uuid)

            val credentials = pagesService.credentials(serviceEnvironment.id)!!
            response.map { it.environment.name } shouldBe listOf(ModelConstants.DEFAULT_ENVIRONMENT_NAME)
            response.single().accessKey shouldBe credentials.accessKey
            response.single().secretKey shouldBe credentials.secretKey
        }

        @Test
        fun `credentials of one environment answers that environment alone`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "narrowed", emptyMap(), tenant.permissions)
            deployPage(deploymentService, environmentService, serviceEnvironmentsRepository, tenant, page)
            val environment = environmentService.getDefault(tenant.id, tenant.permissions).shouldNotBeNull()

            val response = controller.credentials(tenantPrincipal(tenant), page.id.uuid, environment.id.uuid)

            response.map { it.environment.id } shouldBe listOf(environment.id.uuid.toString())
            response.single().secretKey.shouldNotBeBlank()
        }

        /** The keys are minted by the first deployment into an environment. */
        @Test
        fun `credentials of a page that was never deployed are empty`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "undeployed", emptyMap(), tenant.permissions)

            val response = controller.credentials(tenantPrincipal(tenant), page.id.uuid).single()

            response.accessKey shouldBe ""
            response.secretKey shouldBe ""
        }

        @Test
        fun `credentials rejects an environment of another tenant`() {
            val owner = provisionTenant()
            val other = provisionTenant()
            val page = serviceService.create(owner.id, "pages", "own-keys", emptyMap(), owner.permissions)
            val elsewhere = environmentService.getDefault(other.id, other.permissions).shouldNotBeNull()

            shouldThrow<ResponseStatusException> {
                controller.credentials(tenantPrincipal(owner), page.id.uuid, elsewhere.id.uuid)
            }.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `credentials answers not found for a page of another tenant`() {
            val owner = provisionTenant()
            val other = provisionTenant()
            val page = serviceService.create(owner.id, "pages", "foreign-keys", emptyMap(), owner.permissions)

            shouldThrow<ResponseStatusException> {
                controller.credentials(tenantPrincipal(other), page.id.uuid)
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `credentials answers not found for a service of another type`() {
            val tenant = provisionTenant()
            val database = serviceService.create(tenant.id, "postgresql-standalone", "no-keys", emptyMap(), tenant.permissions)

            shouldThrow<ResponseStatusException> {
                controller.credentials(tenantPrincipal(tenant), database.id.uuid)
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `get answers not found for a service of another type`() {
            val tenant = provisionTenant()
            val database = serviceService.create(tenant.id, "postgresql-standalone", "not-a-page", emptyMap(), tenant.permissions)

            shouldThrow<ResponseStatusException> {
                controller.get(tenantPrincipal(tenant), database.id.uuid)
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        // create answers with the page's own response rather than the generic service one,
        // so the publish coordinates come back without a second request
        @Test
        fun `create answers with the created page and its publish coordinates`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreatePageRequest("fresh"))

            response.name shouldBe "fresh"
            response.type shouldBe PagesService.TYPE
            response.environments.map { it.bucket } shouldBe
                listOf("${tenant.name.name}-${ModelConstants.DEFAULT_ENVIRONMENT_NAME}-fresh")
            // nothing is rolled out until the page is deployed like any other service
            response.environments.map { it.deployed } shouldBe listOf(false)
            // the page's own host, which serves the tenant's default environment and no other
            response.environments.single().endpoints shouldBe
                listOf("http://${caddyProxyManager.pageHost(tenant.name.name, "fresh")}")
            response.domains.shouldBeEmpty()
            controller.list(tenantPrincipal(tenant)).items.map { it.name } shouldBe listOf("fresh")
        }

        // the bucket a page publishes to is derived from its name, so the name has to stay
        // unique within the tenant - validateOnCreate refuses the second one
        @Test
        fun `create refuses a name another page already claims`() {
            val tenant = provisionTenant()
            controller.create(tenantPrincipal(tenant), CreatePageRequest("taken"))

            val exception =
                shouldThrow<ValidationErrorsException> {
                    controller.create(tenantPrincipal(tenant), CreatePageRequest("taken"))
                }

            exception.errors.map { it.code } shouldBe listOf(ErrorCodes.NAME_TAKEN)
        }

        // the request carries the domain and environment ids explicitly, and this is the only
        // place that translates them into the configuration attribute the pages manager
        // reconciles from
        @Test
        fun `update assigns the posted domains and answers with them`() {
            val tenant = provisionTenant()
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            val domain = verifiedDomain(tenant.id, "posted.example.com")
            val page = serviceService.create(tenant.id, "pages", "connect", emptyMap(), tenant.permissions)

            val response =
                controller.update(
                    tenantPrincipal(tenant),
                    page.id.uuid,
                    UpdatePageRequest(listOf(PageDomainRequest(domain.id.uuid, environment.id.uuid))),
                )

            response.domains.map { it.domain.name } shouldBe listOf("posted.example.com")
            response.domains.map { it.environment.name } shouldBe listOf(environment.name.name)
            // the domain answers for the environment it was connected to, beside the page's own
            // host - which serves the tenant's default environment, and this is it
            response.environments.single().endpoints shouldContain "http://posted.example.com"
            domainService
                .get(domain.id, adminPermissions())!!
                .assignment!!
                .service.id shouldBe page.id
        }

        // the list is the complete set, so an empty one is an unassign rather than a no-op
        @Test
        fun `update with an empty domain list unassigns the page's domains`() {
            val tenant = provisionTenant()
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            val domain = verifiedDomain(tenant.id, "dropped.example.com")
            val page = serviceService.create(tenant.id, "pages", "disconnect", emptyMap(), tenant.permissions)
            controller.update(
                tenantPrincipal(tenant),
                page.id.uuid,
                UpdatePageRequest(listOf(PageDomainRequest(domain.id.uuid, environment.id.uuid))),
            )

            val response = controller.update(tenantPrincipal(tenant), page.id.uuid, UpdatePageRequest(emptyList()))

            response.domains.shouldBeEmpty()
            domainService.get(domain.id, adminPermissions())!!.assignment.shouldBeNull()
        }

        @Test
        fun `update answers not found for a page that does not exist`() {
            val tenant = provisionTenant()

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.update(tenantPrincipal(tenant), UUID.randomUUID(), UpdatePageRequest(emptyList()))
                }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        // the log store is mocked in BackendServiceTestConfiguration and answers with no
        // series, which is exactly a page that has never served a request
        @Test
        fun `metrics answers a page without traffic with an all zero window`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "quiet", emptyMap(), tenant.permissions)

            val metrics = controller.metrics(tenantPrincipal(tenant), page.id.uuid, null)

            metrics.range shouldBe "24h"
            metrics.buckets shouldHaveSize 24
            metrics.series.map { it.statusClass } shouldBe listOf("2xx", "3xx", "4xx", "5xx")
            metrics.series.forEach { it.values shouldHaveSize 24 }
            metrics.totalRequests shouldBe 0
            metrics.errorRate shouldBe 0.0
            metrics.statusCodes.shouldBeEmpty()
            metrics.bytes shouldHaveSize 24
            metrics.totalBytes shouldBe 0
        }

        @Test
        fun `metrics widens the bucket instead of the column count for the longer ranges`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "ranges", emptyMap(), tenant.permissions)

            controller.metrics(tenantPrincipal(tenant), page.id.uuid, "7d").let {
                it.buckets shouldHaveSize 28
                it.stepSeconds shouldBe 21600
            }
            controller.metrics(tenantPrincipal(tenant), page.id.uuid, "30d").let {
                it.buckets shouldHaveSize 30
                it.stepSeconds shouldBe 86400
            }
        }

        @Test
        fun `metrics of one environment answers that environment's window`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "per-environment", emptyMap(), tenant.permissions)
            val environment = environmentService.getDefault(tenant.id, tenant.permissions).shouldNotBeNull()

            val metrics =
                controller.metrics(tenantPrincipal(tenant), page.id.uuid, null, environment.id.uuid)

            metrics.buckets shouldHaveSize 24
            metrics.totalRequests shouldBe 0
        }

        @Test
        fun `metrics rejects an unknown environment`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "bad-environment", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.metrics(tenantPrincipal(tenant), page.id.uuid, null, UUID.randomUUID())
                }

            exception.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        /** The permissions filter is the authorization, so a foreign environment is unknown. */
        @Test
        fun `metrics rejects an environment of another tenant`() {
            val owner = provisionTenant()
            val other = provisionTenant()
            val page = serviceService.create(owner.id, "pages", "own-page", emptyMap(), owner.permissions)
            val elsewhere = environmentService.getDefault(other.id, other.permissions).shouldNotBeNull()

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.metrics(tenantPrincipal(owner), page.id.uuid, null, elsewhere.id.uuid)
                }

            exception.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `metrics rejects an unknown range`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "bad-range", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ResponseStatusException> { controller.metrics(tenantPrincipal(tenant), page.id.uuid, "1y") }

            exception.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        // the same lookup also rejects a service that is not of type pages, but `pages` is
        // the only type the wizard registry knows, so there is nothing else to create here
        @Test
        fun `metrics answers not found for a page that does not exist`() {
            val tenant = provisionTenant()

            val exception =
                shouldThrow<ResponseStatusException> { controller.metrics(tenantPrincipal(tenant), UUID.randomUUID(), null) }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        // there is no @PreAuthorize to assert on: the permissions filter in the repository
        // is the authorization, so a foreign page is simply never returned to be queried
        @Test
        fun `metrics answers not found for a page of another tenant`() {
            val owner = provisionTenant()
            val other = provisionTenant()
            val page = serviceService.create(owner.id, "pages", "private", emptyMap(), owner.permissions)

            val exception =
                shouldThrow<ResponseStatusException> { controller.metrics(tenantPrincipal(other), page.id.uuid, null) }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
