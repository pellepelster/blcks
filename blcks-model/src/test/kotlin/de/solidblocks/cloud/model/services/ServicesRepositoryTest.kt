package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.ServiceName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.deployments.DeploymentDeletionResult
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.tenantPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.servers.ServerDeletionResult
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServicesRepositoryTest
    @Autowired
    constructor(
        private val repository: ServicesRepository,
        private val entityHealthRepository: EntityHealthRepository,
        private val entityStatusRepository: EntityStatusRepository,
        private val dsl: DSLContext,
    ) {
        @Test
        fun `get surfaces the latest health and status, defaulting to unknown`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(group.id, randomName("service"), "docker", adminPermissions())

            repository.get(service.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.unknown
                it.status.status shouldBe ServiceStatus.unknown
            }

            entityHealthRepository.updateStatus(service.id, HealthStatus.unhealthy)
            entityStatusRepository.updateStatus(service.id, ServiceStatus.error)

            repository.get(service.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.unhealthy
                it.status.status shouldBe ServiceStatus.error
            }
        }

        @Test
        fun `get takes the newest health of its own service, tie-breaking by insertion order`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(group.id, randomName("service"), "docker", adminPermissions())
            val other = repository.create(group.id, randomName("service"), "docker", adminPermissions())

            entityHealthRepository.updateStatus(other.id, HealthStatus.unhealthy)

            // One timestamp for both rows, so only the time-ordered UUIDv7 id can order them.
            val timestamp = modelNow()
            listOf(HealthStatus.unhealthy, HealthStatus.healthy).forEach {
                dsl
                    .insertInto(ENTITY_HEALTH)
                    .columns(ENTITY_HEALTH.ID, ENTITY_HEALTH.ENTITY, ENTITY_HEALTH.STATUS, ENTITY_HEALTH.TIMESTAMP)
                    .values(newId(), service.id.uuid, it.name, timestamp)
                    .execute()
            }

            repository.get(service.id, adminPermissions())!!.health.status shouldBe HealthStatus.healthy
            repository.get(other.id, adminPermissions())!!.health.status shouldBe HealthStatus.unhealthy
        }

        @Test
        fun `create persists a service attached to its resource group`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val name = randomName("service")

            val created = repository.create(resourceGroup.id, name, "docker", adminPermissions())

            created.name shouldBe ServiceName(name)
            created.type shouldBe "docker"
            created.resourceGroup.id shouldBe resourceGroup.id

            repository.get(created.id, adminPermissions())?.name shouldBe ServiceName(name)
            repository.get(ServiceName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `list by resource group returns only that group's services`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val groupA =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val groupB =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())

            repository.create(groupA.id, randomName("service"), "docker", adminPermissions())
            repository.create(groupA.id, randomName("service"), "docker", adminPermissions())
            repository.create(groupB.id, randomName("service"), "docker", adminPermissions())

            repository.list(groupA.id, adminPermissions()) shouldHaveSize 2
            repository.list(groupB.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `markDeleted hides the service and says when it went`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(resourceGroup.id, randomName("service"), "docker", adminPermissions())

            repository.markDeleted(service.id, adminPermissions()) shouldBe ServiceDeleteResult.Deleted

            repository.get(service.id, adminPermissions()).shouldBeNull()
            repository
                .get(service.name, adminPermissions(), showDeleted = true)
                .shouldNotBeNull()
                .deleted
                .shouldNotBeNull()
        }

        @Test
        fun `markDeleted answers not found for a service outside the permissions`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.tenantFixture().tenant

            repository.markDeleted(fixture.service.id, tenantPermissions(other.name)) shouldBe ServiceDeleteResult.NotFound

            repository
                .get(fixture.service.id, adminPermissions())
                .shouldNotBeNull()
                .deleted
                .shouldBeNull()
        }

        @Test
        fun `markDeleted refuses a service with an active deployment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.Deployed
            repository.deployedEnvironmentNames(fixture.service.id) shouldBe listOf(fixture.environment.name.name)

            repository.get(fixture.service.id, adminPermissions()).shouldNotBeNull()
        }

        /** A deployment whose undeploy was requested is still active, but answers its own refusal. */
        @Test
        fun `markDeleted refuses a service whose deployment is being undeployed`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions()) shouldBe
                DeploymentDeletionResult.Requested

            repository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.Undeploying

            repository.get(fixture.service.id, adminPermissions()).shouldNotBeNull()
        }

        /** The undeploy is complete when the machine is gone, not when the deployment says deleted. */
        @Test
        fun `markDeleted refuses a service while the machine of its deleted deployment is being destroyed`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            modelTestbed.deploymentsRepository.markDeleted(deployment.id).marked shouldBe true

            repository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.ServerDeleting
            repository.get(fixture.service.id, adminPermissions()).shouldNotBeNull()

            modelTestbed.serversRepository.markDeleted(fixture.server.id) shouldBe true

            repository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.Deleted
        }

        @Test
        fun `markDeleted refuses a service whose server delete was requested`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            modelTestbed.serversRepository.requestDeletion(fixture.server.id, adminPermissions()) shouldBe
                ServerDeletionResult.Requested

            repository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.ServerDeleting
        }

        /** A link is what another service was configured with; the foreign key cannot see `deleted`. */
        @Test
        fun `markDeleted refuses a service another service links to`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val source = repository.create(fixture.resourceGroup.id, randomName("source"), "docker", adminPermissions())
            modelTestbed.serviceLinksRepository.link(source.id, fixture.tenant.id, 0, listOf(fixture.service.id))

            repository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.Linked
            repository.linkingServiceNames(fixture.service.id) shouldBe listOf(source.name.name)

            repository.get(fixture.service.id, adminPermissions()).shouldNotBeNull()
        }

        /** A domain is the tenant's and merely served by the service, so it outlives it, unassigned. */
        @Test
        fun `markDeleted drops the domains the service served`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = modelTestbed.domainsRepository.create(fixture.tenant.id, "example.com", adminPermissions()).shouldNotBeNull()
            modelTestbed.domainsRepository.assign(domain.id, fixture.service.id, fixture.environment.id, adminPermissions())

            repository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.Deleted

            modelTestbed.domainsRepository
                .get(domain.id, adminPermissions())
                .shouldNotBeNull()
                .assignment
                .shouldBeNull()
        }

        @Test
        fun `tenant scoped permissions only expose that tenant's services`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
            val acmeGroup =
                modelTestbed.resourceGroupsRepository.create(acme.id, randomName("resource-group"), adminPermissions())
            val globexGroup =
                modelTestbed.resourceGroupsRepository.create(globex.id, randomName("resource-group"), adminPermissions())
            repository.create(acmeGroup.id, randomName("service"), "docker", adminPermissions())
            repository.create(globexGroup.id, randomName("service"), "docker", adminPermissions())

            repository.list("srn:*:acme:*:*:*".parsePermissions()) shouldHaveSize 1
        }

        @Test
        fun `empty permissions grant no visibility`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(resourceGroup.id, randomName("service"), "docker", adminPermissions())

            repository.list(ResourcePermissions()) shouldHaveSize 0
            repository.get(service.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `get by name is ambiguous across resource groups and must be scoped`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val groupA =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val groupB =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val shared = ServiceName("shared-service")
            repository.create(groupA.id, shared.name, "docker", adminPermissions())
            repository.create(groupB.id, shared.name, "docker", adminPermissions())

            shouldThrow<IllegalStateException> {
                repository.get(shared, adminPermissions())
            }
        }

        @Test
        fun `create persists the wizard configuration as a json value`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val configuration = mapOf("page1" to mapOf("basic" to mapOf("name" to mapOf("value" to "db"))))

            val created =
                repository.create(resourceGroup.id, randomName("service"), "postgresql", adminPermissions(), configuration)

            val stored = repository.configurationRepository.read(created.id)
            stored.shouldNotBeNull()
            stored shouldBe configuration
        }

        @Test
        fun `listConfigurationVersions requires visibility of the service`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service =
                repository.create(group.id, randomName("service"), "docker", adminPermissions(), mapOf("image" to "nginx"))

            repository.listConfigurationVersions(service.id, adminPermissions()).shouldNotBeNull() shouldHaveSize 1
            repository.listConfigurationVersions(service.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `getConfiguration reads the configuration as of a version`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service =
                repository.create(group.id, randomName("service"), "docker", adminPermissions(), mapOf("foo" to "bar"))
            val second = repository.update(service.id, mapOf("foo" to "yolo"), adminPermissions())!!.configurationVersion!!

            repository.getConfiguration(service.id, adminPermissions(), 0) shouldBe mapOf("foo" to "bar")
            repository.getConfiguration(service.id, adminPermissions(), second) shouldBe mapOf("foo" to "yolo")
        }

        @Test
        fun `getConfiguration without a version reads the newest one`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service =
                repository.create(group.id, randomName("service"), "docker", adminPermissions(), mapOf("foo" to "bar"))
            repository.update(service.id, mapOf("foo" to "yolo"), adminPermissions())

            repository.getConfiguration(service.id, adminPermissions()) shouldBe mapOf("foo" to "yolo")
        }

        /** Exact match: every version stores a full document, so an unknown version is null. */
        @Test
        fun `getConfiguration returns null for a version that does not exist`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service =
                repository.create(group.id, randomName("service"), "docker", adminPermissions(), mapOf("foo" to "bar"))

            repository.getConfiguration(service.id, adminPermissions(), 99).shouldBeNull()
        }

        @Test
        fun `a service is born at version 0 with its configuration as the version 0 document`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())

            val configured =
                repository.create(group.id, randomName("service"), "docker", adminPermissions(), mapOf("foo" to "bar"))
            val bare = repository.create(group.id, randomName("service"), "docker", adminPermissions())

            configured.version shouldBe 0
            repository.getConfiguration(configured.id, adminPermissions(), 0) shouldBe mapOf("foo" to "bar")
            bare.version shouldBe 0
            repository.getConfiguration(bare.id, adminPermissions(), 0) shouldBe emptyMap()
        }

        @Test
        fun `an update bumps the service's version`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(group.id, randomName("service"), "docker", adminPermissions())

            repository.update(service.id, mapOf("foo" to "bar"), adminPermissions())!!.configurationVersion shouldBe 1
            repository.update(service.id, mapOf("foo" to "yolo"), adminPermissions())!!.configurationVersion shouldBe 2

            repository.get(service.id, adminPermissions())!!.version shouldBe 2
        }

        @Test
        fun `update leaves the name untouched`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val name = randomName("service")
            val service = repository.create(group.id, name, "docker", adminPermissions())

            val updated = repository.update(service.id, mapOf("image" to "nginx"), adminPermissions())!!

            updated.configurationVersion shouldBe 1
            updated.service.id shouldBe service.id
            updated.service.name.name shouldBe name
            repository.get(service.id, adminPermissions())?.name?.name shouldBe name
        }

        @Test
        fun `update preserves the configuration when none is provided`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val configuration = mapOf("page1" to mapOf("name" to "db"))
            val service = repository.create(group.id, randomName("service"), "docker", adminPermissions(), configuration)

            val updated = repository.update(service.id, null, adminPermissions())!!

            updated.configurationVersion shouldBe null
            repository.getConfiguration(updated.service.id, adminPermissions()) shouldBe configuration
        }

        @Test
        fun `name uniqueness rejects a second current service with the same name in a resource group`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val name = randomName("service")
            repository.create(group.id, name, "docker", adminPermissions())

            shouldThrow<Exception> {
                repository.create(group.id, name, "docker", adminPermissions())
            }
        }
    }
