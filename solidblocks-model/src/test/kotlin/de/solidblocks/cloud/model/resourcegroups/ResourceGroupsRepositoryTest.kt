package de.solidblocks.cloud.model.resourcegroups

import de.solidblocks.cloud.model.ModelRepositoryTest
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

private fun randomName() = "rg-" + UUID.randomUUID().toString().replace("-", "")

class ResourceGroupsRepositoryTest
    @Autowired
    constructor(
        private val repository: ResourceGroupsRepository,
        private val tenantsRepository: TenantsRepository,
        dsl: DSLContext,
    ) : ModelRepositoryTest(dsl) {
        @Test
        fun `create rejects a name that could forge an srn permission`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "*", adminPermissions())
            }
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "a:b", adminPermissions())
            }
        }

        @Test
        fun `create persists a resource group attached to its tenant`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val name = randomName()

            val created = repository.create(tenant.id, name, adminPermissions())

            created.shouldNotBeNull()
            created.name shouldBe ResourceGroupName(name)
            created.tenant.id shouldBe tenant.id

            repository.get(created.id, adminPermissions())?.name shouldBe ResourceGroupName(name)
            repository.get(tenant.id, ResourceGroupName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `list by tenant returns only that tenant's resource groups`() {
            val tenantA = tenantsRepository.create(randomName(), adminPermissions())
            val tenantB = tenantsRepository.create(randomName(), adminPermissions())

            repository.create(tenantA.id, randomName(), adminPermissions())
            repository.create(tenantA.id, randomName(), adminPermissions())
            repository.create(tenantB.id, randomName(), adminPermissions())

            repository.list(tenantA.id, adminPermissions()) shouldHaveSize 2
            repository.list(tenantB.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `tenant scoped permissions only expose that tenant's resource groups`() {
            val acme = tenantsRepository.create("acme", adminPermissions())
            val globex = tenantsRepository.create("globex", adminPermissions())
            val acmeGroup = repository.create(acme.id, randomName(), adminPermissions())
            repository.create(globex.id, randomName(), adminPermissions())

            val permissions = "srn:acme:*:*".parsePermissions()

            repository.list(permissions) shouldHaveSize 1
            repository.get(acmeGroup.id, permissions)?.id shouldBe acmeGroup.id
        }

        @Test
        fun `empty permissions grant no visibility`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val group = repository.create(tenant.id, randomName(), adminPermissions())

            repository.list(ResourcePermissions()) shouldHaveSize 0
            repository.get(group.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `get by name is ambiguous across tenants and must be scoped`() {
            val tenantA = tenantsRepository.create(randomName(), adminPermissions())
            val tenantB = tenantsRepository.create(randomName(), adminPermissions())
            val shared = ResourceGroupName("shared")
            val groupA = repository.create(tenantA.id, shared.name, adminPermissions())
            repository.create(tenantB.id, shared.name, adminPermissions())

            shouldThrow<IllegalStateException> {
                repository.get(shared, adminPermissions())
            }
            repository.get(tenantA.id, shared, adminPermissions())?.id shouldBe groupA.id
        }
    }
