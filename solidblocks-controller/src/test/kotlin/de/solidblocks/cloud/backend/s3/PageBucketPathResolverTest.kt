package de.solidblocks.cloud.backend.s3

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.matchers.nulls.shouldBeNull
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
@ExtendWith(ModelTestbedExtension::class)
class PageBucketPathResolverTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val tenantsService: TenantsService,
        private val tenantProvisioner: TenantProvisioner,
        private val resolver: PageBucketPathResolver,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        @Test
        fun `a page bucket resolves to the service's directory below its tenant`() {
            val tenant = provisionTenant()
            val page =
                servicesService.createFromWizard(
                    tenant.id,
                    PagesService.TYPE,
                    "my-page",
                    emptyMap(),
                    ResourcePermissions.tenantPermissions(tenant.name),
                )

            resolver.resolve(PagesService.bucket(tenant.name.name, "my-page")) shouldBe
                "tenants/${tenant.resourceId.id}/services/${page.resourceId.id}/s3-data"
        }

        @Test
        fun `an unknown bucket resolves to no directory at all`() {
            resolver.resolve("unknown-bucket").shouldBeNull()
        }
    }
