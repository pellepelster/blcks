package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.createPage
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/**
 * A page's files live in a `<tenant name>-<environment name>-<page name>` bucket, and that name has
 * to lead back to one page, so a name whose bucket is claimed is refused on create. Two pages can
 * reach for one bucket name within a tenant or across two, and both are covered here.
 */
@BackendServiceTest
@DisableJobs
class PagesServiceBucketNamesTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val pagesService: PagesService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val tenantsRepository: TenantsRepository,
        private val resourceGroupService: ResourceGroupService,
        private val environmentService: EnvironmentService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        /**
         * A tenant whose name TenantService.create refuses today, written straight to the model.
         * The rule binds names taken after it, so this pair can still exist and the create check
         * has to catch it. [environmentName] is the second half of the bucket name.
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

        @Test
        fun `a page name free of any other page's bucket is accepted`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironmentName(tenant)

            pagesService.validateOnCreate(tenant.toReference(), "my-site", emptyMap()).shouldBeEmpty()
            createPage(serviceService, tenant, "my-site")

            pagesService
                .pageForBucket(PagesService.bucket(tenant.name.name, environment, "my-site"))!!
                .service.name.name shouldBe "my-site"
        }

        @Test
        fun `a second tenant cannot take a page name that would share a bucket with the first`() {
            // 'x-default-mine-site' is tenant 'x' + environment 'default' + page 'mine-site'
            // just as much as tenant 'x-default' + environment 'mine' + page 'site'
            val tenant = provisionTenant()
            val environment = defaultEnvironmentName(tenant)
            val other = provisionLegacyTenantNamed("${tenant.name.name}-$environment", "mine")
            createPage(serviceService, tenant, "mine-site")

            val errors = pagesService.validateOnCreate(other.toReference(), "site", emptyMap())
            errors.single().code shouldBe ErrorCodes.NAME_TAKEN

            shouldThrow<ValidationErrorsException> { createPage(serviceService, other, "site") }
            // the first page still owns the bucket, rather than the two sharing it
            pagesService
                .pageForBucket(PagesService.bucket(tenant.name.name, environment, "mine-site"))!!
                .service.resourceGroup.tenant.id shouldBe tenant.id
        }

        @Test
        fun `the page created first keeps the bucket regardless of which tenant is which`() {
            // the same pair the other way round: the longer tenant name gets there first
            val tenant = provisionTenant()
            val environment = defaultEnvironmentName(tenant)
            val other = provisionLegacyTenantNamed("${tenant.name.name}-$environment", "mine")
            createPage(serviceService, other, "site")

            shouldThrow<ValidationErrorsException> { createPage(serviceService, tenant, "mine-site") }
            pagesService
                .pageForBucket(PagesService.bucket(other.name.name, "mine", "site"))!!
                .service.resourceGroup.tenant.id shouldBe other.id
        }

        /**
         * The answer is kept in memory after the first resolve (see [PageBucketResolver]), and a
         * kept answer must not outlive the page: the S3 API would place a publish below a deleted
         * page rather than answer NoSuchBucket.
         */
        @Test
        fun `the bucket of a deleted page stops resolving`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironmentName(tenant)
            val page = createPage(serviceService, tenant, "my-site")
            val bucket = PagesService.bucket(tenant.name.name, environment, "my-site")

            pagesService.pageForBucket(bucket)!!.service.id shouldBe page.id

            serviceService.delete(page.id, adminPermissions()) shouldBe true

            pagesService.pageForBucket(bucket).shouldBeNull()
        }

        @Test
        fun `a page name already used within the tenant is refused as a validation error`() {
            val tenant = provisionTenant()
            createPage(serviceService, tenant, "my-site")

            shouldThrow<ValidationErrorsException> { createPage(serviceService, tenant, "my-site") }
        }
    }
