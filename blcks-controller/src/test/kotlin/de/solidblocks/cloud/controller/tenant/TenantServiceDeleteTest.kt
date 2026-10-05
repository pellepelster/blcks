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

            verify(keycloakManager, atLeastOnce()).isDeleted(target(tenant))
            verify(tenantStorageManager, atLeastOnce()).isDeleted(target(tenant))
        }

        @Test
        fun `the delete waits while the keycloak group survives, and nothing below it is touched`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!

            doReturn(false).`when`(keycloakManager).isDeleted(target(tenant))

            tenantService.requestDeletion(TenantName(name), adminPermissions()).shouldNotBeNull()
            destroy(tenant.id) shouldBe false

            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull()
            modelTestbed.dsl.fetchCount(RESOURCE_GROUPS, RESOURCE_GROUPS.TENANT.eq(tenant.id.uuid)) shouldBe 1

            verify(keycloakManager, atLeastOnce()).requestDeletion(target(tenant))
            verify(tenantStorageManager, never()).requestDeletion(target(tenant))
        }

        @Test
        fun `the delete waits while stored data survives, so the rows that find it stay`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!

            doReturn(false).`when`(tenantStorageManager).isDeleted(target(tenant))

            tenantService.requestDeletion(TenantName(name), adminPermissions()).shouldNotBeNull()
            destroy(tenant.id) shouldBe false

            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull()
            modelTestbed.dsl.fetchCount(RESOURCE_GROUPS, RESOURCE_GROUPS.TENANT.eq(tenant.id.uuid)) shouldBe 1
        }

        private fun target(tenant: TenantEntity) = TenantDeletionTarget(tenant.id, tenant.resourceId, tenant.name)

        private fun verifiedDomain(
            tenant: TenantId,
            name: String,
        ) = domainService.verifyAsAdmin(domainService.create(tenant, name, adminPermissions()).id, adminPermissions())!!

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
