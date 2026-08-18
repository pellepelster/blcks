package de.solidblocks.cloud.model.servertypes

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServerTypesRepositoryTest
    @Autowired
    constructor(
        private val repository: ServerTypesRepository,
    ) {
        @Test
        fun `create persists a server type retrievable by id and by name`(modelTestbed: ModelTestbed) {
            val name = randomName("server-type")
            val provider = modelTestbed.providerFixture().provider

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
        fun `create rejects an invalid name`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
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
        fun `list returns all server types`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            repository.create(
                randomName("server-type"),
                provider.id,
                cpus = 2,
                memory = 4096,
                diskSize = 40,
                diskType = DiskType.SSD,
                adminPermissions(),
            )
            repository.create(
                randomName("server-type"),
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
        fun `get by name reflects whether a server type of that name is present`(modelTestbed: ModelTestbed) {
            val name = randomName("server-type")
            val provider = modelTestbed.providerFixture().provider

            (repository.get(ServerTypeName(name), adminPermissions()) != null) shouldBe false
            repository.create(name, provider.id, cpus = 2, memory = 4096, diskSize = 40, diskType = DiskType.SSD, adminPermissions())
            (repository.get(ServerTypeName(name), adminPermissions()) != null) shouldBe true
        }

        @Test
        fun `the same name is allowed under different providers but a name-only lookup is then ambiguous`(modelTestbed: ModelTestbed) {
            val providerA = modelTestbed.providerFixture().provider
            val providerB = modelTestbed.providerFixture().provider
            val name = randomName("server-type")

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
        fun `a duplicate name under the same provider is rejected`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            val name = randomName("server-type")
            repository.create(name, provider.id, cpus = 1, memory = 1024, diskSize = 10, diskType = DiskType.SSD, adminPermissions())

            shouldThrow<Exception> {
                repository.create(name, provider.id, cpus = 2, memory = 2048, diskSize = 20, diskType = DiskType.SSD, adminPermissions())
            }
        }
    }
