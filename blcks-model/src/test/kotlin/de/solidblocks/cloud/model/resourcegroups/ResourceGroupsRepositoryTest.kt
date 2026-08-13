package de.solidblocks.cloud.model.resourcegroups

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import io.kotest.assertions.throwables.shouldThrow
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
class ResourceGroupsRepositoryTest
    @Autowired
    constructor(
        private val repository: ResourceGroupsRepository,
    ) {
        @Test
        fun `create rejects a name that could forge an srn permission`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "*", adminPermissions())
            }
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "a:b", adminPermissions())
            }
        }

        @Test
        fun `create persists a resource group attached to its tenant`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val name = randomName("resource-group")

            val created = repository.create(tenant.id, name, adminPermissions())

            created.shouldNotBeNull()
            created.name shouldBe ResourceGroupName(name)
            created.tenant.id shouldBe tenant.id

            repository.get(created.id, adminPermissions())?.name shouldBe ResourceGroupName(name)
            repository.get(tenant.id, ResourceGroupName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `list by tenant returns only that tenant's resource groups`(modelTestbed: ModelTestbed) {
            val tenantA = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val tenantB = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            repository.create(tenantA.id, randomName("resource-group"), adminPermissions())
            repository.create(tenantA.id, randomName("resource-group"), adminPermissions())
            repository.create(tenantB.id, randomName("resource-group"), adminPermissions())

            repository.list(tenantA.id, adminPermissions()) shouldHaveSize 2
            repository.list(tenantB.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `tenant scoped permissions only expose that tenant's resource groups`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
            val acmeGroup = repository.create(acme.id, randomName("resource-group"), adminPermissions())
            repository.create(globex.id, randomName("resource-group"), adminPermissions())

            val permissions = "srn:*:acme:*:*:*".parsePermissions()

            repository.list(permissions) shouldHaveSize 1
            repository.get(acmeGroup.id, permissions)?.id shouldBe acmeGroup.id
        }

        @Test
        fun `empty permissions grant no visibility`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group = repository.create(tenant.id, randomName("resource-group"), adminPermissions())

            repository.list(ResourcePermissions()) shouldHaveSize 0
            repository.get(group.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `get by name is ambiguous across tenants and must be scoped`(modelTestbed: ModelTestbed) {
            val tenantA = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val tenantB = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val shared = ResourceGroupName("shared")
            val groupA = repository.create(tenantA.id, shared.name, adminPermissions())
            repository.create(tenantB.id, shared.name, adminPermissions())

            shouldThrow<IllegalStateException> {
                repository.get(shared, adminPermissions())
            }
            repository.get(tenantA.id, shared, adminPermissions())?.id shouldBe groupA.id
        }
    }
