package de.solidblocks.cloud.model.providers

import de.solidblocks.cloud.model.ModelRepositoryTest
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import java.util.UUID

private fun randomName() = "provider-" + UUID.randomUUID().toString().replace("-", "")

class ProvidersRepositoryTest
    @Autowired
    constructor(
        applicationContext: ApplicationContext,
        private val repository: ProvidersRepository,
    ) : ModelRepositoryTest(applicationContext) {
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
