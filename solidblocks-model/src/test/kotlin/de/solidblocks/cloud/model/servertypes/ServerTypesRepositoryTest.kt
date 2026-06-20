package de.solidblocks.cloud.model.servertypes

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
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
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(SERVER_TYPES).execute()
        }

        @Test
        fun `create persists a server type retrievable by id and by name`() {
            val name = randomName()

            val created = repository.create(name, cpus = 4, memory = 8192, diskSize = 80, diskType = DiskType.SSD, adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name shouldBe ServerTypeName(name)
            created.cpus shouldBe 4
            created.memory shouldBe 8192
            created.diskSize shouldBe 80
            created.diskType shouldBe DiskType.SSD

            repository.get(created.id, adminPermissions()).shouldNotBeNull()
            repository.get(ServerTypeName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create rejects an invalid name`() {
            shouldThrow<IllegalArgumentException> {
                repository.create("in valid", cpus = 1, memory = 1024, diskSize = 10, diskType = DiskType.SSD, adminPermissions())
            }
        }

        @Test
        fun `list returns all server types`() {
            repository.create(randomName(), cpus = 2, memory = 4096, diskSize = 40, diskType = DiskType.SSD, adminPermissions())
            repository.create(randomName(), cpus = 8, memory = 16384, diskSize = 160, diskType = DiskType.NVME, adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2
        }

        @Test
        fun `exists reflects whether a server type of that name is present`() {
            val name = randomName()

            repository.exists(ServerTypeName(name), adminPermissions()) shouldBe false
            repository.create(name, cpus = 2, memory = 4096, diskSize = 40, diskType = DiskType.SSD, adminPermissions())
            repository.exists(ServerTypeName(name), adminPermissions()) shouldBe true
        }
    }
