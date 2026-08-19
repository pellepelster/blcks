package de.solidblocks.cloud.backend.s3

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServiceService
import de.solidblocks.cloud.backend.tenant.TenantService
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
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
        private val serviceService: ServiceService,
        private val tenantService: TenantService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsRepository: TenantsRepository,
        private val resourceGroupService: ResourceGroupService,
        private val servicesRepository: ServicesRepository,
        private val resolver: PageBucketPathResolver,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        /**
         * A tenant whose name TenantService.create would refuse today, written straight to
         * the model - the rule that keeps tenant names out of each other's bucket namespace
         * only binds names taken after it, so this is what a pair registered before it looks
         * like, and the case the resolver still has to hold up against.
         */
        private fun provisionLegacyTenantNamed(name: String): TenantEntity {
            val tenant = tenantsRepository.create(name, adminPermissions())
            resourceGroupService.create(tenant.id, ModelConstants.DEFAULT_RESOURCE_GROUP_NAME, adminPermissions())
            return tenant
        }

        private fun createPage(
            tenant: TenantEntity,
            name: String,
        ) = serviceService.createFromWizard(
            tenant.id,
            PagesService.TYPE,
            name,
            emptyMap(),
            ResourcePermissions.tenantPermissions(tenant.name),
        )

        /**
         * A page whose bucket name is already claimed, which PagesService.validateOnCreate
         * refuses today - written straight to the model to reproduce the pair that could
         * still be created before that check existed.
         */
        private fun createLegacyPage(
            tenant: TenantEntity,
            name: String,
        ) {
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)
            val resourceGroup = resourceGroupService.getDefault(tenant.id, permissions)!!
            servicesRepository.create(resourceGroup.id, name, PagesService.TYPE, permissions)
        }

        @Test
        fun `a page bucket resolves to the service's directory below its tenant`() {
            val tenant = provisionTenant()
            val page = createPage(tenant, "my-page")

            val resolved = resolver.resolve(PagesService.bucket(tenant.name.name, "my-page"))

            resolved.toString() shouldBe "tenants/${tenant.resourceId.id}/services/${page.resourceId.id}/s3-data"
            // the web server serves the same files by path, so the two must not drift apart
            resolved.toString() shouldBe ModelConstants.serviceS3DataDir(tenant.resourceId.id, page.resourceId.id)
        }

        @Test
        fun `an unknown bucket resolves to no directory at all`() {
            resolver.resolve("unknown-bucket").shouldBeNull()
        }

        @Test
        fun `a bucket name two tenants' pages claim resolves to no directory at all`() {
            // both halves of '<tenant>-<page>' may contain dashes, so 'acme-my-site' names
            // tenant 'acme' page 'my-site' just as well as tenant 'acme-my' page 'site' -
            // and a tenant name is chosen at registration, so the collision is anyone's to
            // create. Resolving it to either page would put one tenant's uploads in the
            // other's directory, so a contested name resolves to nothing.
            val tenant = provisionTenant()
            val other = provisionLegacyTenantNamed("${tenant.name.name}-my")

            createPage(tenant, "my-site")
            createLegacyPage(other, "site")

            resolver.resolve("${tenant.name.name}-my-site").shouldBeNull()
        }
    }
