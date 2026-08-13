package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServersRepositoryTest
    @Autowired
    constructor(
        private val repository: ServersRepository,
    ) {
        @Test
        fun `create persists an unassigned server, retrievable by id`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType

            val created = repository.create(serverType.id, name = "web-1", adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name.name shouldBe "web-1"
            created.serverType.id shouldBe serverType.id

            val fetched = repository.get(created.id, adminPermissions()).shouldNotBeNull()
            fetched.shouldBeInstanceOf<ServerEntity>()
            fetched.serverType.id shouldBe serverType.id

            // round-trips by its public resource id too
            repository.get(created.resourceId, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create rejects a name that could forge an srn permission`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType

            shouldThrow<IllegalArgumentException> {
                repository.create(serverType.id, "*", adminPermissions())
            }
            shouldThrow<IllegalArgumentException> {
                repository.create(serverType.id, "a:b", adminPermissions())
            }
        }

        @Test
        fun `get by name throws for duplicate server names instead of silently returning null`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val shared = randomName("server")
            val created = repository.create(serverType.id, shared, adminPermissions())

            repository.get(ServerName(shared), adminPermissions())?.id shouldBe created.id

            repository.create(serverType.id, shared, adminPermissions())

            shouldThrow<IllegalStateException> {
                repository.get(ServerName(shared), adminPermissions())
            }
        }

        @Test
        fun `create persists a tenant server carrying its tenant reference`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val created = repository.create(serverType.id, name = "web-1", tenant.id, adminPermissions())

            created.tenant.id shouldBe tenant.id
            created.tenant.resourceId shouldBe tenant.resourceId

            val fetched = repository.get(created.id, adminPermissions()).shouldNotBeNull()
            fetched.shouldBeInstanceOf<TenantServerEntity>()
            fetched.tenant.id shouldBe tenant.id
        }

        @Test
        fun `updateIpAddresses persists the ip addresses`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType

            val created = repository.create(serverType.id, name = "web-1", adminPermissions())
            created.ipAddressV4.shouldBeNull()
            created.ipAddressV6.shouldBeNull()

            val updated =
                repository
                    .updateIpAddresses(created.id, "192.168.1.10", "2001:db8::1", adminPermissions())
                    .shouldNotBeNull()
            updated.ipAddressV4 shouldBe "192.168.1.10"
            updated.ipAddressV6 shouldBe "2001:db8::1"

            val fetched = repository.get(created.id, adminPermissions()).shouldNotBeNull()
            fetched.ipAddressV4 shouldBe "192.168.1.10"
            fetched.ipAddressV6 shouldBe "2001:db8::1"

            repository
                .updateIpAddresses(created.id, null, null, adminPermissions())
                .shouldNotBeNull()
                .ipAddressV4
                .shouldBeNull()
        }

        @Test
        fun `updateDeployment assigns and clears the deployment reference on an environment server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 1)

            fixture.server.deployment.shouldBeNull()

            val updated =
                repository
                    .updateDeployment(fixture.server.id, deployment.id, adminPermissions())
                    .shouldNotBeNull()
                    .shouldBeInstanceOf<EnvironmentServerEntity>()
            updated.deployment.shouldNotBeNull().id shouldBe deployment.id

            repository
                .updateDeployment(fixture.server.id, null, adminPermissions())
                .shouldNotBeNull()
                .shouldBeInstanceOf<EnvironmentServerEntity>()
                .deployment
                .shouldBeNull()
        }

        @Test
        fun `updateIpAddresses returns null for an invisible server`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixture = modelTestbed.tenantFixture()

            val unassigned = repository.create(serverType.id, name = "web-1", adminPermissions())

            val tenantPermissions = ResourcePermissions.tenantPermissions(fixture.tenant.name)
            repository.updateIpAddresses(unassigned.id, "192.168.1.10", null, tenantPermissions).shouldBeNull()
            repository
                .get(unassigned.id, adminPermissions())
                .shouldNotBeNull()
                .ipAddressV4
                .shouldBeNull()
        }

        @Test
        fun `list returns each server as its assignment subtype`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixture = modelTestbed.tenantFixture()

            val unassigned = repository.create(serverType.id, name = "web-unassigned", adminPermissions())
            val tenantServer = repository.create(serverType.id, name = "web-tenant", fixture.tenant.id, adminPermissions())
            val environmentServer =
                modelTestbed.environmentServersRepository.create(
                    serverType.id,
                    name = "web-environment",
                    fixture.environment.id,
                    adminPermissions(),
                )

            val all = repository.list(adminPermissions())
            all shouldHaveSize 3
            all.filterIsInstance<ServerEntity>().map { it.id } shouldBe listOf(unassigned.id)
            all.filterIsInstance<TenantServerEntity>().map { it.id } shouldBe listOf(tenantServer.id)
            all.filterIsInstance<EnvironmentServerEntity>().map { it.id } shouldBe listOf(environmentServer.id)

            repository.listUnassigned(adminPermissions()).map { it.id } shouldBe listOf(unassigned.id)
            repository.list(fixture.tenant.id, adminPermissions()).map { it.id } shouldBe listOf(tenantServer.id)
        }

        @Test
        fun `list filters by server type`(modelTestbed: ModelTestbed) {
            val typeA = modelTestbed.serverTypeFixture().serverType
            val typeB = modelTestbed.serverTypeFixture().serverType

            val serverA = repository.create(typeA.id, name = "web-1", adminPermissions())
            repository.create(typeB.id, name = "web-2", adminPermissions())

            repository.list(typeA.id, adminPermissions()).map { it.id } shouldBe listOf(serverA.id)
        }

        @Test
        fun `listAll returns tenant and environment servers of a tenant`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixtureA = modelTestbed.tenantFixture()
            val fixtureB = modelTestbed.tenantFixture()

            val tenantServer = repository.create(serverType.id, name = "web-tenant", fixtureA.tenant.id, adminPermissions())
            val environmentServer =
                modelTestbed.environmentServersRepository.create(
                    serverType.id,
                    name = "web-environment",
                    fixtureA.environment.id,
                    adminPermissions(),
                )
            repository.create(serverType.id, name = "web-other", fixtureB.tenant.id, adminPermissions())
            repository.create(serverType.id, name = "web-unassigned", adminPermissions())

            repository.listAll(fixtureA.tenant.id, adminPermissions()).map { it.id } shouldContainExactlyInAnyOrder
                listOf(tenantServer.id, environmentServer.id)
        }

        @Test
        fun `tenant scoped permissions see the tenant's servers including environment servers`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixtureA = modelTestbed.tenantFixture()
            val fixtureB = modelTestbed.tenantFixture()

            val tenantServer = repository.create(serverType.id, name = "web-a", fixtureA.tenant.id, adminPermissions())
            val environmentServer =
                modelTestbed.environmentServersRepository.create(
                    serverType.id,
                    name = "web-a-env",
                    fixtureA.environment.id,
                    adminPermissions(),
                )
            repository.create(serverType.id, name = "web-b", fixtureB.tenant.id, adminPermissions())
            val unassigned = repository.create(serverType.id, name = "web-shared", adminPermissions())

            val tenantAPermissions = ResourcePermissions.tenantPermissions(fixtureA.tenant.name)
            repository.list(tenantAPermissions).map { it.id } shouldContainExactlyInAnyOrder
                listOf(tenantServer.id, environmentServer.id)
            repository.get(tenantServer.id, tenantAPermissions).shouldNotBeNull()
            repository.get(environmentServer.id, tenantAPermissions).shouldNotBeNull()
            repository.get(unassigned.id, tenantAPermissions).shouldBeNull()

            repository.list(adminPermissions()) shouldHaveSize 4
        }
    }
