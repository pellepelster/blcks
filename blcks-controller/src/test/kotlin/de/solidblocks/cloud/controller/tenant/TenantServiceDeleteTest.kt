package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.Constants.jobName
import de.solidblocks.cloud.backend.deployment.DeploymentDiffJob
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.s3.TenantStorageManager
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_CONFIGURATIONS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.core.tenant.TenantDeletionTarget
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/**
 * The end of a tenant delete: what the systems outside the database remove, what the purge takes,
 * and where the delete stops when one of those systems cannot finish.
 *
 * The jobs are off, so the test drives [TenantService.advanceDeletion] itself and stands in for the
 * entity destroy jobs, marking deleted what a provisioner would have. [TenantDeletionTest] covers
 * the walk over the steps that leads here.
 */
@BackendServiceTest
@DisableJobs
class TenantServiceDeleteTest
    @Autowired
    constructor(
        private val tenantService: TenantService,
        private val serviceService: ServiceService,
        private val domainService: DomainService,
        private val environmentService: EnvironmentService,
        private val deploymentService: DeploymentService,
        private val tenantProvisioner: TenantProvisioner,
        private val keycloakManager: KeycloakManager,
        private val tenantStorageManager: TenantStorageManager,
        private val tenantsRepository: TenantsRepository,
        private val deploymentsRepository: DeploymentsRepository,
        private val serversRepository: ServersRepository,
        private val environmentsRepository: EnvironmentsRepository,
        private val scheduler: Scheduler,
    ) {
        @Test
        fun `the delete removes the whole tenant graph and cleans up keycloak and stored data`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)

            // a page service with an assigned domain, deployed into the default environment
            val page = serviceService.create(tenant.id, PagesService.TYPE, "site", emptyMap(), permissions)
            val domain = verifiedDomain(tenant.id, "wipe.example.com")
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            serviceService.update(
                page.id,
                mapOf(
                    "domains" to
                        listOf(mapOf("entity" to domain.id.uuid.toString(), "environment" to environment.id.uuid.toString())),
                ),
                permissions,
            )
            val deployment = deploymentService.create(page.id, environment.id, null, permissions)
            scheduler.hasJob(jobName(DeploymentDiffJob::class.java), deployment) shouldBe true

            tenantService.requestDeletion(TenantName(name), adminPermissions()).shouldNotBeNull()
            destroy(tenant.id) shouldBe true

            // the deployment's jobs sit in a group named after its service and environment, not
            // after its id, and have to go with the rows all the same
            scheduler.hasJob(jobName(DeploymentDiffJob::class.java), deployment) shouldBe false

            tenantService.getByName(TenantName(name), adminPermissions()).shouldBeNull()
            val dsl = modelTestbed.dsl
            dsl.fetchCount(USERS, USERS.TENANT.eq(tenant.id.uuid)) shouldBe 0
            dsl.fetchCount(RESOURCE_GROUPS, RESOURCE_GROUPS.TENANT.eq(tenant.id.uuid)) shouldBe 0
            dsl.fetchCount(ENVIRONMENTS, ENVIRONMENTS.TENANT.eq(tenant.id.uuid)) shouldBe 0
            dsl.fetchCount(DOMAINS, DOMAINS.ID.eq(domain.id.uuid)) shouldBe 0
            dsl.fetchCount(SERVICES, SERVICES.ID.eq(page.id.uuid)) shouldBe 0
            dsl.fetchCount(DEPLOYMENTS, DEPLOYMENTS.SERVICE.eq(page.id.uuid)) shouldBe 0
            dsl.fetchCount(SECRETS, SECRETS.SERVICE.eq(page.id.uuid)) shouldBe 0
            dsl.fetchCount(SERVICE_CONFIGURATIONS, SERVICE_CONFIGURATIONS.SERVICE.eq(page.id.uuid)) shouldBe 0
            dsl.fetchCount(SERVICE_ARTIFACTS, SERVICE_ARTIFACTS.SERVICE.eq(page.id.uuid)) shouldBe 0

            // both systems outside the database are steps of the walk, asked before the wipe. The
            // keycloak manager is a mock here and holds nothing, so it is asked and skipped.
            verify(keycloakManager, atLeastOnce()).isDeleted(target(tenant))
            verify(tenantStorageManager, atLeastOnce()).isDeleted(target(tenant))
        }

        @Test
        fun `the delete waits while the keycloak group survives, and nothing below it is touched`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!

            // the target is unique to this test, so the general stub keeps serving the others
            doReturn(false).`when`(keycloakManager).isDeleted(target(tenant))

            tenantService.requestDeletion(TenantName(name), adminPermissions()).shouldNotBeNull()
            destroy(tenant.id) shouldBe false

            // the rows survive: they are what the next run needs to find the external data again
            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull()
            modelTestbed.dsl.fetchCount(RESOURCE_GROUPS, RESOURCE_GROUPS.TENANT.eq(tenant.id.uuid)) shouldBe 1

            // the step is asked again on every run rather than failing the delete
            verify(keycloakManager, atLeastOnce()).requestDeletion(target(tenant))
            // and the step after it never starts, so nothing is removed out of order
            verify(tenantStorageManager, never()).requestDeletion(target(tenant))
        }

        @Test
        fun `the delete waits while stored data survives, so the rows that find it stay`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!

            // resource ids are unique per tenant, so the other tests keep the real behaviour;
            // doReturn, so stubbing the spy does not run the real check first
            doReturn(false).`when`(tenantStorageManager).isDeleted(target(tenant))

            tenantService.requestDeletion(TenantName(name), adminPermissions()).shouldNotBeNull()
            destroy(tenant.id) shouldBe false

            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull()
            modelTestbed.dsl.fetchCount(RESOURCE_GROUPS, RESOURCE_GROUPS.TENANT.eq(tenant.id.uuid)) shouldBe 1
        }

        /** The tenant as a delete step is given it, for stubbing and verifying the steps. */
        private fun target(tenant: TenantEntity) = TenantDeletionTarget(tenant.id, tenant.resourceId, tenant.name)

        /** A domain the tenant has proven, which is the only kind a page can serve. */
        private fun verifiedDomain(
            tenant: TenantId,
            name: String,
        ) = domainService.verifyAsAdmin(domainService.create(tenant, name, adminPermissions()).id, adminPermissions())!!

        /**
         * Runs [TenantDestroyJob] until the tenant's row is gone, standing in for the entity
         * destroy jobs after every run. Answers whether the tenant was wiped within [runs], which
         * is one run per family plus the wipe, with room to spare.
         */
        private fun destroy(
            tenant: TenantId,
            runs: Int = 12,
        ): Boolean {
            repeat(runs) {
                val current = tenantsRepository.get(tenant, adminPermissions()) ?: return true
                tenantService.advanceDeletion(current)
                markDestroyed(tenant)
            }
            return tenantsRepository.get(tenant, adminPermissions()) == null
        }

        /** What the entity destroy jobs would have recorded once their resources were gone. */
        private fun markDestroyed(tenant: TenantId) {
            deploymentsRepository
                .activeDeployments(tenant, adminPermissions())
                .filter { it.deletionRequested != null }
                .forEach { deploymentsRepository.markDeleted(it.id) }

            serversRepository
                .listAll(tenant, adminPermissions())
                .filter { it.isActive && it.deletionRequested != null }
                .forEach { serversRepository.markDeleted(it.id) }

            environmentsRepository
                .list(tenant, adminPermissions())
                .filter { it.deletionRequested != null }
                .forEach { environmentsRepository.markDeleted(it.id) }
        }
    }
