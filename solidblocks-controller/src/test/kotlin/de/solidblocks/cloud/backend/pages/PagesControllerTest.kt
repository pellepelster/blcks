package de.solidblocks.cloud.backend.pages

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.domain.DomainsService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class PagesControllerTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val entityStatusService: EntityStatusService,
        private val caddyProxyManager: CaddyProxyManager,
        private val entityHealthService: EntityHealthService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
        private val pagesService: PagesService,
        private val domainsService: DomainsService,
    ) {
        private val controller =
            PagesController(servicesService, entityStatusService, caddyProxyManager, pagesService, domainsService)

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        private fun principal(tenant: TenantEntity) =
            SolidblocksJwtPrincipal(
                subject = UUID.randomUUID().toString(),
                email = "actor@blcks.local",
                groups = listOf("/${tenant.name.name}"),
                tenant = tenant.id,
                tenantName = tenant.name,
            )

        @Test
        fun `list returns page services with their latest status and health`() {
            val tenant = provisionTenant()
            val page = servicesService.createFromWizard(tenant.id, "pages", "with-status", emptyMap(), permissions(tenant))
            servicesService.createFromWizard(tenant.id, "pages", "without-status", emptyMap(), permissions(tenant))
            entityStatusService.updateStatus(page.id, EntityStatus.ok)
            entityHealthService.updateStatus(page.id, HealthStatus.healthy)

            val pages = controller.list(principal(tenant)).associateBy { it.name }

            pages.keys shouldBe setOf("with-status", "without-status")
            pages["with-status"]!!.status shouldBe "ok"
            // the publish coordinates a client needs
            pages["with-status"]!!.bucket shouldBe "${tenant.name.name}-with-status"
            pages["with-status"]!!.s3Endpoint shouldBe caddyProxyManager.s3Endpoint
            val credentials = pagesService.credentials(page.id)!!
            pages["with-status"]!!.accessKey shouldBe credentials.accessKey
            pages["with-status"]!!.secretKey shouldBe credentials.secretKey
            pages["with-status"]!!.health shouldBe "healthy"
            pages["without-status"]!!.status shouldBe "unknown"
            pages["without-status"]!!.health shouldBe "unknown"
        }
    }
