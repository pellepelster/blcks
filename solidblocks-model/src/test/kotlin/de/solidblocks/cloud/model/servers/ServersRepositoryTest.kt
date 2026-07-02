package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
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
        fun `create persists a server referencing a server type, retrievable by id`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType

            val created = repository.create(serverType.id, name = "web-1", tenant = null, environment = null, adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name shouldBe "web-1"
            created.serverType.id shouldBe serverType.id
            created.tenant.shouldBeNull()
            created.environment.shouldBeNull()
            created.serverStatus shouldBe ServerStatus.UNKNOWN

            val fetched = repository.get(created.id, adminPermissions()).shouldNotBeNull()
            fetched.serverType.id shouldBe serverType.id
            fetched.serverStatus shouldBe ServerStatus.UNKNOWN

            // round-trips by its public resource id too
            repository.get(created.resourceId, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create stores the optional tenant and environment references`(modelTestbed: ModelTestbed) {
            val serverType = modelTestbed.serverTypeFixture().serverType
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val environment =
                modelTestbed.environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val created =
                repository.create(serverType.id, name = "web-1", tenant = tenant.id, environment = environment.id, adminPermissions())

            val fetched = repository.get(created.id, adminPermissions()).shouldNotBeNull()
            fetched.name shouldBe "web-1"
            fetched.serverType.id shouldBe serverType.id
            fetched.tenant?.id shouldBe tenant.id
            fetched.environment?.id shouldBe environment.id
        }

        @Test
        fun `list filters by server type, tenant and environment`(modelTestbed: ModelTestbed) {
            val typeA = modelTestbed.serverTypeFixture().serverType
            val typeB = modelTestbed.serverTypeFixture().serverType
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val environment =
                modelTestbed.environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val scoped =
                repository.create(typeA.id, name = "web-1", tenant = tenant.id, environment = environment.id, adminPermissions())
            repository.create(typeB.id, name = "web-2", tenant = null, environment = null, adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2
            repository.list(typeA.id, adminPermissions()).map { it.id } shouldBe listOf(scoped.id)
            repository.list(tenant.id, adminPermissions()).map { it.id } shouldBe listOf(scoped.id)
            repository.list(environment.id, adminPermissions()).map { it.id } shouldBe listOf(scoped.id)
        }
    }
