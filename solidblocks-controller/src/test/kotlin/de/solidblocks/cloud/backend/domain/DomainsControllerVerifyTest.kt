package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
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
class DomainsControllerVerifyTest
    @Autowired
    constructor(
        private val domainsService: DomainsService,
        private val baseConfiguration: SolidblocksBaseConfiguration,
        private val entityHealthService: EntityHealthService,
    ) {
        private val controller = DomainsController(domainsService, baseConfiguration)

        private fun principal(tenant: TenantEntity) =
            SolidblocksJwtPrincipal(
                subject = UUID.randomUUID().toString(),
                email = "actor@blcks.local",
                groups = listOf("/${tenant.name.name}"),
                tenant = tenant.id,
                tenantName = tenant.name,
            )

        @Test
        fun `getDomainVerification returns the controller ip addresses and the latest health`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainsService.create(tenant.id, "example.com", adminPermissions())
            entityHealthService.updateStatus(domain.id, HealthStatus.healthy)

            val response = controller.verify(principal(tenant), domain.id.uuid)

            response.ipAddresses shouldBe baseConfiguration.effectiveIpAddresses
            response.health shouldBe HealthStatus.healthy.name
        }

        @Test
        fun `getDomainVerification defaults to unknown health for a fresh domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainsService.create(tenant.id, "fresh.example.com", adminPermissions())

            val response = controller.verify(principal(tenant), domain.id.uuid)

            response.health shouldBe HealthStatus.unknown.name
        }
    }
