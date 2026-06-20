package de.solidblocks.cloud.model.providers

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.entities.ProviderName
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

private fun randomName() = "provider-" + UUID.randomUUID().toString().replace("-", "")

@SpringBootTest(classes = [ModelTestConfiguration::class])
class ProvidersRepositoryTest
    @Autowired
    constructor(
        private val repository: ProvidersRepository,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(PROVIDERS).execute()
        }

        @Test
        fun `create persists a provider retrievable by id and by name`() {
            val name = randomName()

            val created = repository.create(name, type = "cloud", adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name shouldBe ProviderName(name)
            created.type shouldBe "cloud"

            repository.get(created.id, adminPermissions()).shouldNotBeNull()
            repository.get(ProviderName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create rejects an invalid name`() {
            shouldThrow<IllegalArgumentException> {
                repository.create("in valid", type = "cloud", adminPermissions())
            }
        }

        @Test
        fun `list returns all providers`() {
            repository.create(randomName(), type = "cloud", adminPermissions())
            repository.create(randomName(), type = "baremetal", adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2
        }

        @Test
        fun `exists reflects whether a provider of that name is present`() {
            val name = randomName()

            repository.exists(ProviderName(name), adminPermissions()) shouldBe false
            repository.create(name, type = "cloud", adminPermissions())
            repository.exists(ProviderName(name), adminPermissions()) shouldBe true
        }
    }
