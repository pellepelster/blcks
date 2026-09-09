package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * The tenant delete end to end at the service layer: the request, the steps in delete order, and
 * the wipe that closes it.
 *
 * The jobs are off, so the test drives [TenantService.advanceDeletion] itself, one call per run of
 * [TenantDestroyJob], and stands in for the entity destroy jobs by marking a machine and an
 * environment deleted where a provisioner would have.
 */
@BackendServiceTest
@DisableJobs
class TenantDeletionTest
    @Autowired
    constructor(
        private val tenantService: TenantService,
        private val tenantsRepository: TenantsRepository,
        private val servicesRepository: ServicesRepository,
        private val serversRepository: ServersRepository,
        private val domainsRepository: DomainsRepository,
        private val environmentsRepository: EnvironmentsRepository,
        private val steps: List<TenantDeletionStep>,
    ) {
        @Test
        fun `every step has a stage of its own, and they are the ones the order names`() {
            steps.map { it.stage } shouldBe steps.map { it.stage }.distinct()
            // the families of entities first, then the systems that hold tenant data outside the
            // database, which are keyed by the tenant and outlive every row above them
            steps.sortedBy { it.stage }.map { it.what } shouldBe
                listOf("deployments", "services", "servers", "domains", "environments", "keycloak", "stored data")
            steps.single { it.what == "deployments" }.stage shouldBe TenantDeletionStages.DEPLOYMENTS
        }

        @Test
        fun `requestDeletion records the request without removing anything`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val requested = tenantService.requestDeletion(fixture.tenant.name, adminPermissions()).shouldNotBeNull()

            requested.deletionRequested.shouldNotBeNull()
            requested.deleted.shouldBeNull()
            // the tenant still holds everything it held; the destroy job is what takes it apart
            servicesRepository.list(fixture.tenant.id, adminPermissions()).shouldNotBeNull().size shouldBe 1
            serversRepository.listAll(fixture.tenant.id, adminPermissions()).single().isActive shouldBe true
        }

        @Test
        fun `requestDeletion for a tenant that is not there answers null`() {
            tenantService.requestDeletion(TenantName("no-such-tenant"), adminPermissions()).shouldBeNull()
        }

        @Test
        fun `the destroy walks the families in delete order and wipes the tenant last`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val tenant = fixture.tenant.id
            val domain =
                modelTestbed.domainsRepository.create(tenant, "delete-me.example.com", adminPermissions()).shouldNotBeNull()

            tenantService.requestDeletion(fixture.tenant.name, adminPermissions()).shouldNotBeNull()

            // the services go first of the families this fixture has; a deployment it never had
            advance(tenant)
            servicesRepository.list(tenant, adminPermissions()).shouldBeEmpty()
            serversRepository
                .listAll(tenant, adminPermissions())
                .single()
                .deletionRequested
                .shouldBeNull()

            // then the machine, which its own destroy job reports as gone
            advance(tenant)
            serversRepository
                .listAll(tenant, adminPermissions())
                .single()
                .deletionRequested
                .shouldNotBeNull()
            domainsRepository.get(domain.id, adminPermissions()).shouldNotBeNull()
            serversRepository.markDeleted(fixture.server.id) shouldBe true

            // then the domains, which are deleted for good rather than marked
            advance(tenant)
            domainsRepository.get(domain.id, adminPermissions()).shouldBeNull()

            // then the environment, which its own destroy job reports as gone
            advance(tenant)
            environmentsRepository
                .get(fixture.environment.id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldNotBeNull()
            environmentsRepository.markDeleted(fixture.environment.id) shouldBe true

            // the systems outside the database hold nothing of this tenant, so they cost no run of
            // their own: a step that is already deleted is skipped, and this run wipes the tenant
            // and the purge takes its row
            advance(tenant)
            tenantsRepository.get(tenant, adminPermissions()).shouldBeNull()
            environmentsRepository.get(fixture.environment.id, adminPermissions()).shouldBeNull()
        }

        @Test
        fun `a wipe left half done by a failed purge is retried without asking the steps again`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val tenant = fixture.tenant.id

            tenantService.requestDeletion(fixture.tenant.name, adminPermissions()).shouldNotBeNull()

            // the state a wipe that failed at its purge leaves: every step is through, the rows are not
            environmentsRepository.requestDeletion(fixture.environment.id, adminPermissions())
            environmentsRepository.markDeleted(fixture.environment.id) shouldBe true
            tenantsRepository.markDeleted(tenant) shouldBe true

            advance(tenant)

            tenantsRepository.get(tenant, adminPermissions()).shouldBeNull()
        }

        /** One run of [TenantDestroyJob], reading the tenant the way the job does. */
        private fun advance(tenant: TenantId) =
            tenantService.advanceDeletion(tenantsRepository.get(tenant, adminPermissions()).shouldNotBeNull())
    }
