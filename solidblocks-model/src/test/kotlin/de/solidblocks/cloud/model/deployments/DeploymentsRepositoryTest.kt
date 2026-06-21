package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

private fun randomName() = "d-" + UUID.randomUUID().toString().replace("-", "")

@SpringBootTest(classes = [ModelTestConfiguration::class])
class DeploymentsRepositoryTest
    @Autowired
    constructor(
        private val repository: DeploymentsRepository,
        private val servicesRepository: ServicesRepository,
        private val environmentsRepository: EnvironmentsRepository,
        private val resourceGroupsRepository: ResourceGroupsRepository,
        private val tenantsRepository: TenantsRepository,
        private val statusRepository: EntityStatusRepository,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(SERVERS).execute()
            dsl.deleteFrom(DEPLOYMENTS).execute()
            dsl.deleteFrom(ENTITY_STATUS).execute()
            dsl.deleteFrom(SERVICES).execute()
            dsl.deleteFrom(ENVIRONMENTS).execute()
            dsl.deleteFrom(RESOURCE_GROUPS).execute()
            dsl.deleteFrom(TENANTS).execute()
        }

        private data class Fixture(
            val serviceId: ServiceId,
            val environmentId: EnvironmentId,
        )

        private fun fixture(): Fixture {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service = servicesRepository.create(resourceGroup.id, randomName(), "docker", adminPermissions())
            val environment =
                environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            return Fixture(service.id, environment.id)
        }

        @Test
        fun `create persists a deployment retrievable by id with its breadcrumbs`() {
            val fixture = fixture()

            val created = repository.create(fixture.serviceId, 0, fixture.environmentId, adminPermissions())

            created.service.id shouldBe fixture.serviceId
            created.environment.id shouldBe fixture.environmentId
            created.supersededBy.shouldBeNull()

            repository.get(created.id, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `creating a new deployment supersedes the previous active one`() {
            val fixture = fixture()

            val first = repository.create(fixture.serviceId, 0, fixture.environmentId, adminPermissions())
            val second = repository.create(fixture.serviceId, 1, fixture.environmentId, adminPermissions())

            repository.activeDeployments(fixture.environmentId, adminPermissions()).let {
                it shouldHaveSize 1
                it.single().id shouldBe second.id
            }
            repository.isActive(first.id, adminPermissions()) shouldBe false
            repository.isActive(second.id, adminPermissions()) shouldBe true
            repository.previousDeployment(second.id)?.id shouldBe first.id
        }

        @Test
        fun `the active deployment surfaces on the environment entity`() {
            val fixture = fixture()
            val deployment = repository.create(fixture.serviceId, 0, fixture.environmentId, adminPermissions())

            val environment = environmentsRepository.get(fixture.environmentId, adminPermissions())!!

            environment.activeDeployments shouldHaveSize 1
            environment.activeDeployments.single().id shouldBe deployment.id
        }

        @Test
        fun `deployments are retrievable by resource id and listable by service, environment and tenant`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service = servicesRepository.create(resourceGroup.id, randomName(), "docker", adminPermissions())
            val environment =
                environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val deployment = repository.create(service.id, 0, environment.id, adminPermissions())

            repository.get(deployment.resourceId, adminPermissions())?.id shouldBe deployment.id
            repository.list(service.id, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
            repository.list(environment.id, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
            repository.list(tenant.id, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
            repository.hasActiveDeployment(environment.id, service.id, 0, adminPermissions()) shouldBe true
        }

        @Test
        fun `the active deployment is reachable by service, tenant and globally`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service = servicesRepository.create(resourceGroup.id, randomName(), "docker", adminPermissions())
            val environment =
                environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val first = repository.create(service.id, 0, environment.id, adminPermissions())
            val second = repository.create(service.id, 1, environment.id, adminPermissions())

            repository.activeDeployment(environment.id, service.id, adminPermissions())?.id shouldBe second.id
            repository.activeDeployments(service.id, adminPermissions()).map { it.id } shouldBe listOf(second.id)
            repository.activeDeployments(tenant.id, adminPermissions()).map { it.id } shouldBe listOf(second.id)
            repository.activeDeployments().map { it.id } shouldBe listOf(second.id)
            repository.previousDeployment(second.id)?.id shouldBe first.id
        }

        @Test
        fun `a resource group scoped permission only exposes that group's deployments`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val groupA = resourceGroupsRepository.create(tenant.id, "rga", adminPermissions())
            val groupB = resourceGroupsRepository.create(tenant.id, "rgb", adminPermissions())
            val serviceA = servicesRepository.create(groupA.id, randomName(), "docker", adminPermissions())
            val serviceB = servicesRepository.create(groupB.id, randomName(), "docker", adminPermissions())
            val environment =
                environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val deploymentA = repository.create(serviceA.id, 0, environment.id, adminPermissions())
            repository.create(serviceB.id, 0, environment.id, adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2
            repository
                .list("srn:${tenant.name.name}:rga:*".parsePermissions())
                .map { it.id } shouldBe listOf(deploymentA.id)
        }

        @Test
        fun `a deployment still resolves its pinned service after the service is updated`() {
            val fixture = fixture()
            val deployment = repository.create(fixture.serviceId, 0, fixture.environmentId, adminPermissions())

            // updating the service supersedes the pinned version with a new one
            servicesRepository.update(fixture.serviceId, randomName(), adminPermissions()).shouldNotBeNull()
            servicesRepository.get(fixture.serviceId, adminPermissions()).shouldBeNull()

            repository.get(deployment.id, adminPermissions())!!.service.id shouldBe fixture.serviceId
        }

        @Test
        fun `entity status surfaces on the deployment and drives runningDeployments`() {
            val fixture = fixture()
            val deployment = repository.create(fixture.serviceId, 0, fixture.environmentId, adminPermissions())

            repository.get(deployment.id, adminPermissions())?.status.shouldBeNull()
            repository.runningDeployments(fixture.serviceId, fixture.environmentId) shouldBe 0

            statusRepository.updateStatus(deployment.id, EntityStatus.applyRunning)

            repository.get(deployment.id, adminPermissions())?.status shouldBe EntityStatus.applyRunning
            repository.runningDeployments(fixture.serviceId, fixture.environmentId) shouldBe 1
        }
    }
