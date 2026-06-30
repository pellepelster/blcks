package de.solidblocks.cloud.model.servertypes

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

private fun randomName() = "st-" + UUID.randomUUID().toString().replace("-", "")

@SpringBootTest(classes = [ModelTestConfiguration::class])
class ServerTypesRepositoryTest
    @Autowired
    constructor(
        private val repository: ServerTypesRepository,
        private val providersRepository: ProvidersRepository,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ACTIVITY_LOG).execute()
            dsl.deleteFrom(SERVERS).execute()
            dsl.deleteFrom(SERVER_TYPES).execute()
            dsl.deleteFrom(PROVIDERS).execute()
        }

        private fun createProvider() = providersRepository.create(randomName(), "libvirt", adminPermissions())

        @Test
        fun `create persists a server type retrievable by id and by name`() {
            val name = randomName()
            val provider = createProvider()

            val created =
                repository.create(
                    name,
                    provider.id,
                    cpus = 4,
                    memory = 8192,
                    diskSize = 80,
                    diskType = DiskType.SSD,
                    adminPermissions(),
                )

            created.id.uuid.version() shouldBe 7
            created.name shouldBe ServerTypeName(name)
            created.provider.id shouldBe provider.id
            created.cpus shouldBe 4
            created.memory shouldBe 8192
            created.diskSize shouldBe 80
            created.diskType shouldBe DiskType.SSD

            repository.get(created.id, adminPermissions()).shouldNotBeNull()
            repository.get(ServerTypeName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create rejects an invalid name`() {
            val provider = createProvider()
            shouldThrow<IllegalArgumentException> {
                repository.create(
                    "in valid",
                    provider.id,
                    cpus = 1,
                    memory = 1024,
                    diskSize = 10,
                    diskType = DiskType.SSD,
                    adminPermissions(),
                )
            }
        }

        @Test
        fun `list returns all server types`() {
            val provider = createProvider()
            repository.create(
                randomName(),
                provider.id,
                cpus = 2,
                memory = 4096,
                diskSize = 40,
                diskType = DiskType.SSD,
                adminPermissions(),
            )
            repository.create(
                randomName(),
                provider.id,
                cpus = 8,
                memory = 16384,
                diskSize = 160,
                diskType = DiskType.NVME,
                adminPermissions(),
            )

            repository.list(adminPermissions()) shouldHaveSize 2
        }

        @Test
        fun `exists reflects whether a server type of that name is present`() {
            val name = randomName()
            val provider = createProvider()

            repository.exists(ServerTypeName(name), adminPermissions()) shouldBe false
            repository.create(name, provider.id, cpus = 2, memory = 4096, diskSize = 40, diskType = DiskType.SSD, adminPermissions())
            repository.exists(ServerTypeName(name), adminPermissions()) shouldBe true
        }

        @Test
        fun `the same name is allowed under different providers but a name-only lookup is then ambiguous`() {
            val providerA = createProvider()
            val providerB = createProvider()
            val name = randomName()

            val a =
                repository.create(
                    name,
                    providerA.id,
                    cpus = 1,
                    memory = 1024,
                    diskSize = 10,
                    diskType = DiskType.SSD,
                    adminPermissions(),
                )
            val b =
                repository.create(
                    name,
                    providerB.id,
                    cpus = 1,
                    memory = 1024,
                    diskSize = 10,
                    diskType = DiskType.SSD,
                    adminPermissions(),
                )

            // the name is unique per provider, not globally, so both rows persist
            a.id shouldNotBe b.id
            repository.list(adminPermissions()) shouldHaveSize 2

            // a name-only lookup can no longer disambiguate the two providers' types
            shouldThrow<IllegalStateException> {
                repository.get(ServerTypeName(name), adminPermissions())
            }
        }

        @Test
        fun `a duplicate name under the same provider is rejected`() {
            val provider = createProvider()
            val name = randomName()
            repository.create(name, provider.id, cpus = 1, memory = 1024, diskSize = 10, diskType = DiskType.SSD, adminPermissions())

            shouldThrow<Exception> {
                repository.create(name, provider.id, cpus = 2, memory = 2048, diskSize = 20, diskType = DiskType.SSD, adminPermissions())
            }
        }
    }
