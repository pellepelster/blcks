package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@BackendServiceTest
@DisableJobs
class PagesServiceDomainsTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val domainService: DomainService,
        private val environmentService: EnvironmentService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val activityLogService: ActivityLogService,
        private val domainsRepository: DomainsRepository,
        private val baseConfiguration: SolidblocksBaseConfiguration,
    ) {
        /**
         * A domain below the root domain cannot be made through the service any more; this is a row
         * from before that refusal, written the way the repository alone would.
         */
        @Test
        fun `a stored domain below the root domain is rejected when assigned`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val domain = domainsRepository.create(tenant.id, "blog.acme.${baseConfiguration.rootDomain}", adminPermissions())!!
            // verified, so the refusal below is for the name alone
            domainsRepository.verify(domain.id, adminPermissions())
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(page.id, domains(domain.id to environment.id), tenant.permissions)
                }
            exception.errors.single().code shouldBe ErrorCodes.NAME_RESERVED

            domainService.get(domain.id, adminPermissions())!!.assignment.shouldBeNull()
        }

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun defaultEnvironment(tenant: TenantEntity) = environmentService.getDefault(tenant.id, adminPermissions())!!

        /** A domain the tenant has proven, which is the only kind a page can serve. */
        private fun verifiedDomain(
            tenant: TenantId,
            name: String,
        ) = domainService.verifyAsAdmin(domainService.create(tenant, name, adminPermissions()).id, adminPermissions())!!

        @Test
        fun `a pending domain is rejected when assigned`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val domain = domainService.create(tenant.id, "pending.example.com", adminPermissions())
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(page.id, domains(domain.id to environment.id), tenant.permissions)
                }
            exception.errors.single().code shouldBe ErrorCodes.DOMAIN_NOT_VERIFIED

            domainService.get(domain.id, adminPermissions())!!.assignment.shouldBeNull()
        }

        /** The configuration value the editor sends: one `{entity, environment}` per domain. */
        private fun domains(vararg assignments: Pair<DomainId, EnvironmentId>) =
            mapOf(
                "domains" to
                    assignments.map { (domain, environment) ->
                        mapOf("entity" to domain.uuid.toString(), "environment" to environment.uuid.toString())
                    },
            )

        private fun assignedIn(
            domain: DomainId,
            environment: EnvironmentEntity,
        ) = domainService
            .get(domain, adminPermissions())!!
            .assignment
            .shouldNotBeNull()
            .environment.id shouldBe environment.id

        @Test
        fun `updating a page with selected domains assigns them and deselection unassigns`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val domain = verifiedDomain(tenant.id, "connected.example.com")
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            serviceService.update(page.id, domains(domain.id to environment.id), tenant.permissions)

            domainService
                .get(domain.id, adminPermissions())!!
                .assignment
                .shouldNotBeNull()
                .service.id shouldBe page.id
            assignedIn(domain.id, environment)
            domainService.listForService(page.id, adminPermissions()).map { it.id } shouldBe listOf(domain.id)
            // the assignment is overlaid on configuration reads, not stored in the config json
            serviceService.getConfiguration(page.id, tenant.permissions)!!["domains"] shouldBe
                domains(domain.id to environment.id)["domains"]

            serviceService.update(page.id, mapOf("domains" to emptyList<String>()), tenant.permissions)

            domainService.get(domain.id, adminPermissions())!!.assignment.shouldBeNull()
            serviceService.getConfiguration(page.id, tenant.permissions)!!["domains"] shouldBe emptyList<String>()
        }

        /** A domain is the tenant's; the page it served goes, the domain stays, unassigned. */
        @Test
        fun `deleting a page unassigns its domains`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val domain = verifiedDomain(tenant.id, "leaving.example.com")
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)
            serviceService.update(page.id, domains(domain.id to environment.id), tenant.permissions)
            assignedIn(domain.id, environment)

            serviceService.delete(page.id, tenant.permissions) shouldBe true

            domainService.get(domain.id, adminPermissions())!!.assignment.shouldBeNull()
            domainService.listForService(page.id, adminPermissions()).shouldBeEmpty()
        }

        @Test
        fun `a domain is assigned to an environment that has no deployment`() {
            val tenant = provisionTenant()
            val staging = environmentService.create(tenant.id, "staging", false, adminPermissions())
            val domain = verifiedDomain(tenant.id, "staging.example.com")
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            serviceService.update(page.id, domains(domain.id to staging.id), tenant.permissions)

            assignedIn(domain.id, staging)
        }

        @Test
        fun `an assignment moves to another environment`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val staging = environmentService.create(tenant.id, "staging", false, adminPermissions())
            val domain = verifiedDomain(tenant.id, "moving.example.com")
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            serviceService.update(page.id, domains(domain.id to environment.id), tenant.permissions)
            serviceService.update(page.id, domains(domain.id to staging.id), tenant.permissions)

            assignedIn(domain.id, staging)
        }

        @Test
        fun `a configuration without the domains attribute leaves assignments untouched`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val domain = verifiedDomain(tenant.id, "untouched.example.com")
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)
            serviceService.update(page.id, domains(domain.id to environment.id), tenant.permissions)

            serviceService.update(page.id, mapOf("other" to "value"), tenant.permissions)

            domainService
                .get(domain.id, adminPermissions())!!
                .assignment
                .shouldNotBeNull()
                .service.id shouldBe page.id
        }

        @Test
        fun `assigned and unassigned domains are logged below the update entry`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val first = verifiedDomain(tenant.id, "first.example.com")
            val second = verifiedDomain(tenant.id, "second.example.com")
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            serviceService.update(page.id, domains(first.id to environment.id), tenant.permissions)
            serviceService.update(page.id, domains(second.id to environment.id), tenant.permissions)

            // the page's log also holds the entries of the deployments each update triggers,
            // so only the update trees are looked at here
            val entries = activityLogService.logs(adminPermissions(), page.id).items
            val subEntries = entries.filter { it.parent != null }.groupBy { it.parent }

            entries
                .filter { it.line.startsWith("configuration for ${page.logText()} updated") }
                .map { root -> subEntries[root.id].orEmpty().map { it.line } }
                .shouldContainExactlyInAnyOrder(
                    listOf("${first.logText()} was added in ${environment.logText()}"),
                    listOf(
                        "${first.logText()} was removed",
                        "${second.logText()} was added in ${environment.logText()}",
                    ),
                )
        }

        @Test
        fun `a domain assigned to another service is rejected`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val domain = verifiedDomain(tenant.id, "taken.example.com")
            val first = serviceService.create(tenant.id, "pages", "first", emptyMap(), tenant.permissions)
            val second = serviceService.create(tenant.id, "pages", "second", emptyMap(), tenant.permissions)
            serviceService.update(first.id, domains(domain.id to environment.id), tenant.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(second.id, domains(domain.id to environment.id), tenant.permissions)
                }
            exception.errors.single().code shouldBe ErrorCodes.DOMAIN_IN_USE
        }

        @Test
        fun `an unknown domain id is rejected`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(page.id, domains(DomainId(UUID.randomUUID()) to environment.id), tenant.permissions)
                }
            exception.errors.single().code shouldBe ErrorCodes.UNKNOWN_DOMAIN
        }

        @Test
        fun `an unknown environment id is rejected`() {
            val tenant = provisionTenant()
            val domain = verifiedDomain(tenant.id, "nowhere.example.com")
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(page.id, domains(domain.id to EnvironmentId(UUID.randomUUID())), tenant.permissions)
                }
            exception.errors.single().code shouldBe ErrorCodes.UNKNOWN_ENVIRONMENT
        }

        @Test
        fun `the same domain listed twice is rejected`() {
            val tenant = provisionTenant()
            val environment = defaultEnvironment(tenant)
            val staging = environmentService.create(tenant.id, "staging", false, adminPermissions())
            val domain = verifiedDomain(tenant.id, "twice.example.com")
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
                        page.id,
                        domains(domain.id to environment.id, domain.id to staging.id),
                        tenant.permissions,
                    )
                }
            exception.errors.single().code shouldBe ErrorCodes.DUPLICATE_VALUE
        }

        @Test
        fun `an entry that is not a pair of ids is rejected`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "site", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
                        page.id,
                        mapOf("domains" to listOf(mapOf("entity" to "nope", "environment" to "nope"))),
                        tenant.permissions,
                    )
                }
            exception.errors.map { it.code }.toSet() shouldBe setOf(ErrorCodes.INVALID_VALUE)
        }

        @Test
        fun `another tenant's domain is rejected`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val foreignDomain = verifiedDomain(tenantB.id, "foreign.example.com")
            val page = serviceService.create(tenantA.id, "pages", "site", emptyMap(), tenantA.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
                        page.id,
                        domains(foreignDomain.id to defaultEnvironment(tenantA).id),
                        tenantA.permissions,
                    )
                }
            exception.errors.single().code shouldBe ErrorCodes.UNKNOWN_DOMAIN
        }
    }
