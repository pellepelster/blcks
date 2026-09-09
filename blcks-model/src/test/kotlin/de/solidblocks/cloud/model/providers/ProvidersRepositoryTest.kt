package de.solidblocks.cloud.model.providers

import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ProvidersRepositoryTest
    @Autowired
    constructor(
        private val repository: ProvidersRepository,
    ) {
        @Test
        fun `create persists a provider retrievable by id and by name`() {
            val name = randomName("provider")

            val created = repository.create(name, type = "cloud", adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name shouldBe ProviderName(name)
            created.type shouldBe "cloud"
            created.description shouldBe null

            repository.get(created.id, adminPermissions()).shouldNotBeNull()
            repository.get(ProviderName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create persists the description`() {
            val created =
                repository.create(randomName("provider"), type = "cloud", adminPermissions(), "Hetzner Cloud, Falkenstein")

            created.description shouldBe "Hetzner Cloud, Falkenstein"
            repository.get(created.id, adminPermissions())?.description shouldBe "Hetzner Cloud, Falkenstein"
        }

        // absent and blank are one state, so nothing downstream has to tell them apart
        @Test
        fun `create stores a blank description as none`() {
            val created = repository.create(randomName("provider"), type = "cloud", adminPermissions(), "   ")

            created.description shouldBe null
        }

        @Test
        fun `create rejects an invalid name`() {
            shouldThrow<IllegalArgumentException> {
                repository.create("in valid", type = "cloud", adminPermissions())
            }
        }

        @Test
        fun `list returns all providers`() {
            repository.create(randomName("provider"), type = "cloud", adminPermissions())
            repository.create(randomName("provider"), type = "baremetal", adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2
        }

        @Test
        fun `get by name reflects whether a provider of that name is present`() {
            val name = randomName("provider")

            (repository.get(ProviderName(name), adminPermissions()) != null) shouldBe false
            repository.create(name, type = "cloud", adminPermissions())
            (repository.get(ProviderName(name), adminPermissions()) != null) shouldBe true
        }
    }
