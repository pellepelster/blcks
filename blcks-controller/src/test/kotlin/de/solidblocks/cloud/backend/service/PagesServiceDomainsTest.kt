package de.solidblocks.cloud.backend.service

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.tenant.TenantService
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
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
        private val serviceService: ServiceService,
        private val domainService: DomainService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val activityLogService: ActivityLogService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        @Test
        fun `updating a page with selected domains connects them and deselection disconnects`() {
            val tenant = provisionTenant()
            val domain = domainService.create(tenant.id, "connected.example.com", adminPermissions())
            val page = serviceService.createFromWizard(tenant.id, "pages", "site", emptyMap(), permissions(tenant))

            serviceService.update(
                page.id,
                mapOf("domains" to listOf(domain.id.uuid.toString())),
                permissions(tenant),
            )

            domainService.get(domain.id, adminPermissions())!!.service shouldBe page.id
            domainService.listForService(page.id, adminPermissions()).map { it.id } shouldBe listOf(domain.id)
            // the connection is overlaid on configuration reads, not stored in the config json
            serviceService.getConfiguration(page.id, permissions(tenant))!!["domains"] shouldBe
                listOf(domain.id.uuid.toString())

            serviceService.update(page.id, mapOf("domains" to emptyList<String>()), permissions(tenant))

            domainService.get(domain.id, adminPermissions())!!.service.shouldBeNull()
            serviceService.getConfiguration(page.id, permissions(tenant))!!["domains"] shouldBe emptyList<String>()
        }

        @Test
        fun `a configuration without the domains attribute leaves connections untouched`() {
            val tenant = provisionTenant()
            val domain = domainService.create(tenant.id, "untouched.example.com", adminPermissions())
            val page = serviceService.createFromWizard(tenant.id, "pages", "site", emptyMap(), permissions(tenant))
            serviceService.update(page.id, mapOf("domains" to listOf(domain.id.uuid.toString())), permissions(tenant))

            serviceService.update(page.id, mapOf("other" to "value"), permissions(tenant))

            domainService.get(domain.id, adminPermissions())!!.service shouldBe page.id
        }

        @Test
        fun `connected and disconnected domains are logged below the update entry`() {
            val tenant = provisionTenant()
            val first = domainService.create(tenant.id, "first.example.com", adminPermissions())
            val second = domainService.create(tenant.id, "second.example.com", adminPermissions())
            val page = serviceService.createFromWizard(tenant.id, "pages", "site", emptyMap(), permissions(tenant))

            serviceService.update(page.id, mapOf("domains" to listOf(first.id.uuid.toString())), permissions(tenant))
            serviceService.update(page.id, mapOf("domains" to listOf(second.id.uuid.toString())), permissions(tenant))

            // the page's log also holds the entries of the deployments each update triggers,
            // so only the update trees are looked at here
            val entries = activityLogService.logs(adminPermissions(), page.id).entries
            val subEntries = entries.filter { it.parent != null }.groupBy { it.parent }

            entries
                .filter { it.line == "configuration for service 'site' was updated" }
                .map { root -> subEntries[root.id].orEmpty().map { it.line } }
                .shouldContainExactlyInAnyOrder(
                    listOf("domain 'first.example.com' was added"),
                    listOf("domain 'first.example.com' was removed", "domain 'second.example.com' was added"),
                )
        }

        @Test
        fun `a domain connected to another service is rejected`() {
            val tenant = provisionTenant()
            val domain = domainService.create(tenant.id, "taken.example.com", adminPermissions())
            val first = serviceService.createFromWizard(tenant.id, "pages", "first", emptyMap(), permissions(tenant))
            val second = serviceService.createFromWizard(tenant.id, "pages", "second", emptyMap(), permissions(tenant))
            serviceService.update(first.id, mapOf("domains" to listOf(domain.id.uuid.toString())), permissions(tenant))

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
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
            val page = serviceService.createFromWizard(tenant.id, "pages", "site", emptyMap(), permissions(tenant))

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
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
            val foreignDomain = domainService.create(tenantB.id, "foreign.example.com", adminPermissions())
            val page = serviceService.createFromWizard(tenantA.id, "pages", "site", emptyMap(), permissions(tenantA))

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
                        page.id,
                        mapOf("domains" to listOf(foreignDomain.id.uuid.toString())),
                        permissions(tenantA),
                    )
                }
            exception.errors.single().code shouldBe "UNKNOWN_DOMAIN"
        }
    }
