package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DuplicateKeyException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class EnvironmentServersRepositoryTest
    @Autowired
    constructor(
        private val repository: EnvironmentServersRepository,
        private val serversRepository: ServersRepository,
    ) {
        @Test
        fun `create persists an environment server carrying environment and transitive tenant`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixture = modelTestbed.tenantFixture()

            val created = repository.create(serverType.id, name = "web-1", fixture.environment.id, adminPermissions())

            created.name.name shouldBe "web-1"
            created.serverType.id shouldBe serverType.id
            created.environment.id shouldBe fixture.environment.id
            created.environment.tenant.id shouldBe fixture.tenant.id

            val fetched = repository.get(created.id, adminPermissions()).shouldNotBeNull()
            fetched.environment.id shouldBe fixture.environment.id
            fetched.environment.tenant.id shouldBe fixture.tenant.id

            // round-trips by its public resource id too
            repository.get(created.resourceId, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `get returns null for servers in other assignment states`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val unassigned = serversRepository.create(serverType.id, name = "web-unassigned", adminPermissions())
            val tenantServer = serversRepository.create(serverType.id, name = "web-tenant", tenant.id, adminPermissions())

            repository.get(unassigned.id, adminPermissions()).shouldBeNull()
            repository.get(tenantServer.id, adminPermissions()).shouldBeNull()
            repository.get(unassigned.resourceId, adminPermissions()).shouldBeNull()
            repository.get(tenantServer.resourceId, adminPermissions()).shouldBeNull()
        }

        @Test
        fun `list only returns environment servers`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixture = modelTestbed.tenantFixture()

            serversRepository.create(serverType.id, name = "web-unassigned", adminPermissions())
            serversRepository.create(serverType.id, name = "web-tenant", fixture.tenant.id, adminPermissions())
            val environmentServer = repository.create(serverType.id, name = "web-environment", fixture.environment.id, adminPermissions())

            repository.list(adminPermissions()).map { it.id } shouldBe listOf(environmentServer.id)
        }

        @Test
        fun `list by environment returns exactly that environment's servers`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixture = modelTestbed.tenantFixture()
            val otherEnvironment =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = fixture.tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

            val server = repository.create(serverType.id, name = "web-1", fixture.environment.id, adminPermissions())
            repository.create(serverType.id, name = "web-2", otherEnvironment.id, adminPermissions())

            repository.list(fixture.environment.id, adminPermissions()).map { it.id } shouldBe listOf(server.id)
        }

        @Test
        fun `list by tenant returns the environment servers of that tenant's environments`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixtureA = modelTestbed.tenantFixture()
            val fixtureB = modelTestbed.tenantFixture()

            val serverA = repository.create(serverType.id, name = "web-a", fixtureA.environment.id, adminPermissions())
            repository.create(serverType.id, name = "web-b", fixtureB.environment.id, adminPermissions())
            serversRepository.create(serverType.id, name = "web-tenant", fixtureA.tenant.id, adminPermissions())

            repository.list(fixtureA.tenant.id, adminPermissions()).map { it.id } shouldBe listOf(serverA.id)
        }

        @Test
        fun `environment scoped permissions only see that environment's servers`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixture = modelTestbed.tenantFixture()

            val environmentServer = repository.create(serverType.id, name = "web-env", fixture.environment.id, adminPermissions())
            serversRepository.create(serverType.id, name = "web-tenant", fixture.tenant.id, adminPermissions())

            val environmentPermissions =
                ResourcePermissions.parse(listOf("srn:*:${fixture.tenant.name.name}:*:${fixture.environment.name.name}:*"))
            repository.list(environmentPermissions).map { it.id } shouldBe listOf(environmentServer.id)
        }

        @Test
        fun `a server name is unique within its environment`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val fixture = modelTestbed.tenantFixture()
            val otherEnvironment =
                modelTestbed.environmentsRepository
                    .create(
                        fixture.tenant.id,
                        randomName("env"),
                        false,
                        adminPermissions(),
                    ).created()

            repository.create(serverType.id, name = "web-1", fixture.environment.id, adminPermissions())
            // the same name under another parent is a different server
            repository.create(serverType.id, name = "web-1", otherEnvironment.id, adminPermissions())
            serversRepository.create(serverType.id, name = "web-1", fixture.tenant.id, adminPermissions())

            shouldThrow<DuplicateKeyException> {
                repository.create(serverType.id, name = "web-1", fixture.environment.id, adminPermissions())
            }
            shouldThrow<DuplicateKeyException> {
                serversRepository.create(serverType.id, name = "web-1", fixture.tenant.id, adminPermissions())
            }
        }
    }
