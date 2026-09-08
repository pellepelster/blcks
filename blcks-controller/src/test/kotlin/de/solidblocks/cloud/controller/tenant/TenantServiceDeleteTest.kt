package de.solidblocks.cloud.controller.tenant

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
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doReturn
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
        private val scheduler: Scheduler,
    ) {
        @Test
        fun `delete removes the whole tenant graph and cleans up keycloak and stored data`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)

            // a page service with an assigned domain, deployed into the default environment
            val page = serviceService.create(tenant.id, PagesService.TYPE, "site", emptyMap(), permissions)
            val domain = domainService.create(tenant.id, "wipe.example.com", adminPermissions())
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

            tenantService.delete(TenantName(name)) shouldBe true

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

            verify(keycloakManager).deleteTenantData(TenantName(name))
            verify(tenantStorageManager).deleteTenantData(tenant.resourceId)
        }

        @Test
        fun `delete keeps the tenant when the keycloak group survives, so the wipe can be retried`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!

            // the name is unique to this test, so the general stub keeps serving the others
            doReturn(false).`when`(keycloakManager).deleteTenantData(TenantName(name))

            val exception = shouldThrow<IllegalStateException> { tenantService.delete(TenantName(name)) }
            exception.message.shouldNotBeNull() shouldContain "keycloak"

            // the rows survive: they are what a retry needs to find the external data again
            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull()
            modelTestbed.dsl.fetchCount(RESOURCE_GROUPS, RESOURCE_GROUPS.TENANT.eq(tenant.id.uuid)) shouldBe 1

            // every manager still ran: one failing must not stop the others cleaning up
            verify(tenantStorageManager).deleteTenantData(tenant.resourceId)
        }

        @Test
        fun `delete keeps the tenant when the stored data survives, so the wipe can be retried`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!

            // resource ids are unique per tenant, so the other tests keep the real behaviour;
            // doReturn, so stubbing the spy does not run the real delete first
            doReturn(false).`when`(tenantStorageManager).deleteTenantData(tenant.resourceId)

            val exception = shouldThrow<IllegalStateException> { tenantService.delete(TenantName(name)) }
            exception.message.shouldNotBeNull() shouldContain "tenant storage"

            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull()
            modelTestbed.dsl.fetchCount(RESOURCE_GROUPS, RESOURCE_GROUPS.TENANT.eq(tenant.id.uuid)) shouldBe 1
        }

        @Test
        fun `delete returns false for an unknown tenant but still cleans up keycloak`() {
            val name = randomName("ghost")

            tenantService.delete(TenantName(name)) shouldBe false

            verify(keycloakManager).deleteTenantData(TenantName(name))
        }
    }
