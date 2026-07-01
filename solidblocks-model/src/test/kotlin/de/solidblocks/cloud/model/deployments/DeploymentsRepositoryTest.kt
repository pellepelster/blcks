package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.model.ModelRepositoryTest
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypesRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityHealthStatus
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import java.util.UUID

private fun randomName() = "d-" + UUID.randomUUID().toString().replace("-", "")

class DeploymentsRepositoryTest
@Autowired
constructor(
    private val repository: DeploymentsRepository,
    servicesRepository: ServicesRepository,
    environmentsRepository: EnvironmentsRepository,
    resourceGroupsRepository: ResourceGroupsRepository,
    tenantsRepository: TenantsRepository,
    private val healthRepository: EntityHealthRepository,
    val statusRepository: EntityStatusRepository,
    serversRepository: ServersRepository,
    serverTypesRepository: ServerTypesRepository,
    providersRepository: ProvidersRepository,
    applicationContext: ApplicationContext,
) : ModelRepositoryTest(
    applicationContext
) {

    @Test
    fun `create persists a deployment retrievable by id with its breadcrumbs`() {
        val fixture = serviceFixture()

        val created = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())

        created.service.id shouldBe fixture.service
        created.environment.id shouldBe fixture.environment
        created.server.id shouldBe fixture.server
        created.version.shouldBeNull()
        created.supersededBy.shouldBeNull()

        repository.get(created.id, adminPermissions())?.id shouldBe created.id
    }

    @Test
    fun `create persists the pinned configuration version and target server`() {
        val fixture = serviceFixture()

        val created = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions(), version = 3)

        created.version shouldBe 3
        created.server.id shouldBe fixture.server

        repository.get(created.id, adminPermissions())!!.let {
            it.version shouldBe 3
            it.server.id shouldBe fixture.server
        }
    }

    @Test
    fun `creating a new deployment supersedes the previous active one`() {
        val fixture = serviceFixture()

        val first = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())
        val second = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())

        repository.activeDeployments(fixture.environment, adminPermissions()).let {
            it shouldHaveSize 1
            it.single().id shouldBe second.id
        }
        repository.isActive(first.id, adminPermissions()) shouldBe false
        repository.isActive(second.id, adminPermissions()) shouldBe true
        repository.previousDeployment(second.id)?.id shouldBe first.id
    }

    @Test
    fun `the active deployment surfaces on the environment entity`() {
        val fixture = serviceFixture()
        val deployment = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())

        val environment = environmentsRepository.get(fixture.environment, adminPermissions())!!

        environment.activeDeployments shouldHaveSize 1
        environment.activeDeployments.single().id shouldBe deployment.id
    }

    @Test
    fun `deployments are retrievable by resource id and listable by service, environment and tenant`() {
        val fixture = serviceFixture()

        val deployment = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())

        repository.get(deployment.resourceId, adminPermissions())?.id shouldBe deployment.id
        repository.list(fixture.service, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
        repository.list(fixture.environment, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
        repository.list(fixture.tenant, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
        repository.hasActiveDeployment(fixture.environment, fixture.service, adminPermissions()) shouldBe true
    }

    @Test
    fun `the active deployment is reachable by service, tenant and globally`() {
        val fixture = serviceFixture()

        val first = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())
        val second = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())

        repository.activeDeployment(fixture.environment, fixture.service, adminPermissions())?.id shouldBe second.id
        repository.activeDeployments(fixture.service, adminPermissions()).map { it.id } shouldBe listOf(second.id)
        repository.activeDeployments(fixture.tenant, adminPermissions()).map { it.id } shouldBe listOf(second.id)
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

        val provider = providersRepository.create("libvirt", "libvirt", adminPermissions())
        val serverType = serverTypesRepository.create("type1", provider.id, 1, 2, 16, DiskType.SSD, adminPermissions())

        val environment =
            environmentsRepository.create(
                tenant = tenant.id,
                name = randomName(),
                sshPrivateKey = "private",
                sshPublicKey = "public",
                publicDefault = false,
                permissions = adminPermissions(),
            )
        val server = serversRepository.create(serverType.id, "test-server", tenant.id, environment.id, adminPermissions())


        val deploymentA = repository.create(serviceA.id, server.id, environment.id, adminPermissions())
        repository.create(serviceB.id, server.id, environment.id, adminPermissions())

        repository.list(adminPermissions()) shouldHaveSize 2
        repository
            .list("srn:${tenant.name.name}:rga:*".parsePermissions())
            .map { it.id } shouldBe listOf(deploymentA.id)
    }

    @Test
    fun `a deployment still resolves its service after the service is updated`() {
        val fixture = serviceFixture()
        val deployment = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())

        // the service is updated in place, so it keeps its id
        servicesRepository.update(fixture.service, randomName(), adminPermissions()).shouldNotBeNull()

        repository.get(deployment.id, adminPermissions())!!.service.id shouldBe fixture.service
    }

    @Test
    fun `entity status surfaces on the deployment and drives runningDeployments`() {
        val fixture = serviceFixture()
        val deployment = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())

        repository.get(deployment.id, adminPermissions())!!.status.status shouldBe EntityStatus.unknown
        repository.runningDeployments(fixture.service, fixture.environment) shouldBe 0

        statusRepository.updateStatus(deployment.id, EntityStatus.applyRunning)

        repository.get(deployment.id, adminPermissions())!!.status.status shouldBe EntityStatus.applyRunning
        repository.runningDeployments(fixture.service, fixture.environment) shouldBe 1
    }

    @Test
    fun `a deployment surfaces its latest health via the join, defaulting to unknown`() {
        val fixture = serviceFixture()
        val deployment = repository.create(fixture.service, fixture.server, fixture.environment, adminPermissions())

        repository.get(deployment.id, adminPermissions())!!.health.status shouldBe EntityHealthStatus.unknown

        healthRepository.updateStatus(deployment.id, EntityHealthStatus.unhealthy)
        healthRepository.updateStatus(deployment.id, EntityHealthStatus.healthy)

        repository.get(deployment.id, adminPermissions())!!.health.status shouldBe EntityHealthStatus.healthy
    }
}
