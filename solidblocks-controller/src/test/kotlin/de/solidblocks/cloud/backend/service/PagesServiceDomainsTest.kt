package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.domain.DomainsService
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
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
@DisableJobs
@ExtendWith(de.solidblocks.cloud.model.extension.ModelTestbedExtension::class)
class PagesServiceDomainsTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val domainsService: DomainsService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        @Test
        fun `updating a page with selected domains connects them and deselection disconnects`() {
            val tenant = provisionTenant()
            val domain = domainsService.create(tenant.id, "connected.example.com", adminPermissions())
            val page = servicesService.createFromWizard(tenant.id, "pages", "site", emptyMap(), permissions(tenant))

            servicesService.update(
                page.id,
                mapOf("domains" to listOf(domain.id.uuid.toString())),
                permissions(tenant),
            )

            domainsService.get(domain.id, adminPermissions())!!.service shouldBe page.id
            domainsService.listForService(page.id, adminPermissions()).map { it.id } shouldBe listOf(domain.id)
            // the connection is overlaid on configuration reads, not stored in the config json
            servicesService.getConfiguration(page.id, permissions(tenant))!!["domains"] shouldBe
                listOf(domain.id.uuid.toString())

            servicesService.update(page.id, mapOf("domains" to emptyList<String>()), permissions(tenant))

            domainsService.get(domain.id, adminPermissions())!!.service.shouldBeNull()
            servicesService.getConfiguration(page.id, permissions(tenant))!!["domains"] shouldBe emptyList<String>()
        }

        @Test
        fun `a configuration without the domains attribute leaves connections untouched`() {
            val tenant = provisionTenant()
            val domain = domainsService.create(tenant.id, "untouched.example.com", adminPermissions())
            val page = servicesService.createFromWizard(tenant.id, "pages", "site", emptyMap(), permissions(tenant))
            servicesService.update(page.id, mapOf("domains" to listOf(domain.id.uuid.toString())), permissions(tenant))

            servicesService.update(page.id, mapOf("other" to "value"), permissions(tenant))

            domainsService.get(domain.id, adminPermissions())!!.service shouldBe page.id
        }

        @Test
        fun `a domain connected to another service is rejected`() {
            val tenant = provisionTenant()
            val domain = domainsService.create(tenant.id, "taken.example.com", adminPermissions())
            val first = servicesService.createFromWizard(tenant.id, "pages", "first", emptyMap(), permissions(tenant))
            val second = servicesService.createFromWizard(tenant.id, "pages", "second", emptyMap(), permissions(tenant))
            servicesService.update(first.id, mapOf("domains" to listOf(domain.id.uuid.toString())), permissions(tenant))

            val exception =
                shouldThrow<ValidationErrorsException> {
                    servicesService.update(
                        second.id,
                        mapOf("domains" to listOf(domain.id.uuid.toString())),
                        permissions(tenant),
                    )
                }
            exception.errors.single().code shouldBe "DOMAIN_IN_USE"
        }

        @Test
        fun `an unknown domain id is rejected`() {
            val tenant = provisionTenant()
            val page = servicesService.createFromWizard(tenant.id, "pages", "site", emptyMap(), permissions(tenant))

            val exception =
                shouldThrow<ValidationErrorsException> {
                    servicesService.update(
                        page.id,
                        mapOf("domains" to listOf(UUID.randomUUID().toString())),
                        permissions(tenant),
                    )
                }
            exception.errors.single().code shouldBe "UNKNOWN_DOMAIN"
        }

        @Test
        fun `another tenant's domain is rejected`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val foreignDomain = domainsService.create(tenantB.id, "foreign.example.com", adminPermissions())
            val page = servicesService.createFromWizard(tenantA.id, "pages", "site", emptyMap(), permissions(tenantA))

            val exception =
                shouldThrow<ValidationErrorsException> {
                    servicesService.update(
                        page.id,
                        mapOf("domains" to listOf(foreignDomain.id.uuid.toString())),
                        permissions(tenantA),
                    )
                }
            exception.errors.single().code shouldBe "UNKNOWN_DOMAIN"
        }
    }
