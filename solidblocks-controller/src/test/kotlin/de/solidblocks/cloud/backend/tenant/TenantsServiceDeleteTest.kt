package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.domain.DomainsService
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.model.db.tables.references.CONFIGURATION_VALUES
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.s3.storage.S3StorageBackend
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class TenantsServiceDeleteTest
    @Autowired
    constructor(
        private val tenantsService: TenantsService,
        private val servicesService: ServicesService,
        private val domainsService: DomainsService,
        private val tenantProvisioner: TenantProvisioner,
        private val keycloakManager: KeycloakManager,
        private val s3StorageBackend: S3StorageBackend,
    ) {
        @Test
        fun `delete removes the whole tenant graph and cleans up keycloak and bucket data`(modelTestbed: ModelTestbed) {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantsService.getByName(TenantName(name), adminPermissions())!!
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)

            // a page service (auto-deploys into the default environment), a connected domain
            val page = servicesService.createFromWizard(tenant.id, PagesService.TYPE, "site", emptyMap(), permissions)
            val domain = domainsService.create(tenant.id, "wipe.example.com", adminPermissions())
            servicesService.update(page.id, mapOf("domains" to listOf(domain.id.uuid.toString())), permissions)

            tenantsService.delete(TenantName(name)) shouldBe true

            tenantsService.getByName(TenantName(name), adminPermissions()).shouldBeNull()
            val dsl = modelTestbed.dsl
            dsl.fetchCount(USERS, USERS.TENANT.eq(tenant.id.uuid)) shouldBe 0
            dsl.fetchCount(RESOURCE_GROUPS, RESOURCE_GROUPS.TENANT.eq(tenant.id.uuid)) shouldBe 0
            dsl.fetchCount(ENVIRONMENTS, ENVIRONMENTS.TENANT.eq(tenant.id.uuid)) shouldBe 0
            dsl.fetchCount(DOMAINS, DOMAINS.ID.eq(domain.id.uuid)) shouldBe 0
            dsl.fetchCount(SERVICES, SERVICES.ID.eq(page.id.uuid)) shouldBe 0
            dsl.fetchCount(DEPLOYMENTS, DEPLOYMENTS.SERVICE.eq(page.id.uuid)) shouldBe 0
            dsl.fetchCount(SECRETS, SECRETS.SERVICE.eq(page.id.uuid)) shouldBe 0
            dsl.fetchCount(CONFIGURATION_VALUES, CONFIGURATION_VALUES.ENTITY.eq(page.id.uuid)) shouldBe 0

            verify(keycloakManager).deleteGroupWithMembers(name)
            verify(s3StorageBackend).deleteBucket(PagesService.bucket(name, "site"))
        }

        @Test
        fun `delete returns false for an unknown tenant but still cleans up keycloak`() {
            val name = randomName("ghost")

            tenantsService.delete(TenantName(name)) shouldBe false

            verify(keycloakManager).deleteGroupWithMembers(name)
        }
    }
