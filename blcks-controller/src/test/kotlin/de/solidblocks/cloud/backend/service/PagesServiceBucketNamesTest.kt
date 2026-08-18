package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

/**
 * A page's files live in a `<tenant name>-<page name>` bucket and that name has to lead
 * back to exactly one page, so a name whose bucket is already claimed is refused on
 * create. Two pages can reach for one bucket name from within a tenant or across two,
 * and both are covered here.
 */
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class PagesServiceBucketNamesTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val pagesService: PagesService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
        private val tenantsRepository: TenantsRepository,
        private val resourceGroupService: ResourceGroupService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        /**
         * A tenant whose name TenantsService.create refuses today, written straight to the
         * model: the rule keeping tenant names out of each other's bucket namespace only
         * binds names taken after it, so this is the pair that can still exist - and the
         * one the create check has to catch.
         */
        private fun provisionLegacyTenantNamed(name: String): TenantEntity {
            val tenant = tenantsRepository.create(name, adminPermissions())
            resourceGroupService.create(tenant.id, ModelConstants.DEFAULT_RESOURCE_GROUP_NAME, adminPermissions())
            return tenant
        }

        private fun createPage(
            tenant: TenantEntity,
            name: String,
        ) = servicesService.createFromWizard(
            tenant.id,
            PagesService.TYPE,
            name,
            emptyMap(),
            ResourcePermissions.tenantPermissions(tenant.name),
        )

        @Test
        fun `a page name free of any other page's bucket is accepted`() {
            val tenant = provisionTenant()

            pagesService.validateOnCreate(tenant.toReference(), "my-site", emptyMap()).shouldBeEmpty()
            createPage(tenant, "my-site")

            pagesService.pageForBucket(PagesService.bucket(tenant.name.name, "my-site"))!!.name.name shouldBe "my-site"
        }

        @Test
        fun `a second tenant cannot take a page name that would share a bucket with the first`() {
            // 'x-my-site' is 'x' plus page 'my-site' just as much as 'x-my' plus page 'site'
            val tenant = provisionTenant()
            val other = provisionLegacyTenantNamed("${tenant.name.name}-my")
            createPage(tenant, "my-site")

            val errors = pagesService.validateOnCreate(other.toReference(), "site", emptyMap())
            errors.single().code shouldBe "NAME_TAKEN"

            shouldThrow<ValidationErrorsException> { createPage(other, "site") }
            // the first page still owns the bucket, rather than the two sharing it
            pagesService
                .pageForBucket(PagesService.bucket(tenant.name.name, "my-site"))!!
                .resourceGroup.tenant.id shouldBe tenant.id
        }

        @Test
        fun `the page created first keeps the bucket regardless of which tenant is which`() {
            // the same pair the other way round: the longer tenant name gets there first
            val tenant = provisionTenant()
            val other = provisionLegacyTenantNamed("${tenant.name.name}-my")
            createPage(other, "site")

            shouldThrow<ValidationErrorsException> { createPage(tenant, "my-site") }
            pagesService
                .pageForBucket(PagesService.bucket(other.name.name, "site"))!!
                .resourceGroup.tenant.id shouldBe other.id
        }

        @Test
        fun `a page name already used within the tenant is refused as a validation error`() {
            val tenant = provisionTenant()
            createPage(tenant, "my-site")

            shouldThrow<ValidationErrorsException> { createPage(tenant, "my-site") }
        }
    }
