package de.solidblocks.cloud.backend.s3

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.createPage
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@BackendServiceTest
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
        private val environmentService: EnvironmentService,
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
        private fun provisionLegacyTenantNamed(
            name: String,
            environmentName: String,
        ): TenantEntity {
            val tenant = tenantsRepository.create(name, adminPermissions())
            resourceGroupService.create(tenant.id, ModelConstants.DEFAULT_RESOURCE_GROUP_NAME, adminPermissions())
            environmentService.create(tenant.id, environmentName, true, adminPermissions())
            return tenant
        }

        private fun defaultEnvironmentName(tenant: TenantEntity) = environmentService.getDefault(tenant.id, adminPermissions())!!.name.name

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
        fun `a page bucket resolves to the service's directory below its tenant and environment`() {
            val tenant = provisionTenant()
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            val page = createPage(serviceService, tenant, "my-page")

            val resolved = resolver.resolve(PagesService.bucket(tenant.name.name, environment.name.name, "my-page"))

            resolved.toString() shouldBe
                "tenants/${tenant.resourceId.id}/environments/${environment.resourceId.id}/services/${page.resourceId.id}/s3"
            // the web server is rooted at the directory the storage writes to: both come out of
            // the same segments, and this fails the moment one of them is built some other way
            ModelConstants.pageDataDir("/srv/pages", tenant.resourceId, environment.resourceId, page.resourceId) shouldBe
                "/srv/pages/$resolved/${StorageConstants.S3_DATA_DIRECTORY}"
        }

        @Test
        fun `an unknown bucket resolves to no directory at all`() {
            resolver.resolve("unknown-bucket").shouldBeNull()
        }

        @Test
        fun `a bucket name two tenants' pages claim resolves to no directory at all`() {
            // every part of '<tenant>-<environment>-<page>' may contain dashes, so
            // 'acme-default-mine-site' names tenant 'acme' environment 'default' page 'mine-site'
            // just as well as tenant 'acme-default' environment 'mine' page 'site' - and a tenant
            // name is chosen at registration, so the collision is anyone's to create. Resolving
            // it to either page would put one tenant's uploads in the other's directory, so a
            // contested name resolves to nothing.
            val tenant = provisionTenant()
            val environment = defaultEnvironmentName(tenant)
            val other = provisionLegacyTenantNamed("${tenant.name.name}-$environment", "mine")

            createPage(serviceService, tenant, "mine-site")
            createLegacyPage(other, "site")

            resolver.resolve("${tenant.name.name}-$environment-mine-site").shouldBeNull()
        }
    }
