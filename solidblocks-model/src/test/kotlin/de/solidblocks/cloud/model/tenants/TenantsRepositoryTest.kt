package de.solidblocks.cloud.model.tenants

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

private fun randomName() = "t-" + UUID.randomUUID().toString().replace("-", "")

@SpringBootTest(classes = [ModelTestConfiguration::class])
class TenantsRepositoryTest
    @Autowired
    constructor(
        private val repository: TenantsRepository,
        private val resourceGroupsRepository: ResourceGroupsRepository,
        private val environmentsRepository: EnvironmentsRepository,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ACTIVITY_LOG).execute()
            dsl.deleteFrom(SERVERS).execute()
            dsl.deleteFrom(DEPLOYMENTS).execute()
            dsl.deleteFrom(SERVICES).execute()
            dsl.deleteFrom(ENVIRONMENTS).execute()
            dsl.deleteFrom(RESOURCE_GROUPS).execute()
            dsl.deleteFrom(TENANTS).execute()
        }

        @Test
        fun `create persists a tenant retrievable by id and by name`() {
            val name = randomName()

            val created = repository.create(name, adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name shouldBe TenantName(name)
            created.resourceId.id.length shouldBe 12

            repository.get(created.id, adminPermissions()).shouldNotBeNull()
            repository.get(TenantName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create rejects a name that could forge an srn permission`() {
            shouldThrow<IllegalArgumentException> {
                repository.create("*", adminPermissions())
            }
            shouldThrow<IllegalArgumentException> {
                repository.create("acme:globex", adminPermissions())
            }
        }

        @Test
        fun `list returns all tenants`() {
            repository.create(randomName(), adminPermissions())
            repository.create(randomName(), adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2
        }

        @Test
        fun `exists reflects whether a tenant of that name is present`() {
            val name = randomName()

            repository.exists(TenantName(name), adminPermissions()) shouldBe false
            repository.create(name, adminPermissions())
            repository.exists(TenantName(name), adminPermissions()) shouldBe true
        }

        @Test
        fun `tenant scoped permissions only match the named tenant`() {
            val acme = repository.create("acme", adminPermissions())
            repository.create("globex", adminPermissions())

            val permissions = "srn:acme:*:*".parsePermissions()

            repository.list(permissions) shouldHaveSize 1
            repository.get(acme.id, permissions).shouldNotBeNull()
            repository.get(TenantName("globex"), permissions).shouldBeNull()
        }

        @Test
        fun `empty permissions grant no visibility`() {
            val tenant = repository.create(randomName(), adminPermissions())

            repository.list(ResourcePermissions()) shouldHaveSize 0
            repository.get(tenant.id, ResourcePermissions()).shouldBeNull()
            repository.get(tenant.name, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `the tenant carries breadcrumbs for its resource groups and environments`() {
            val tenant = repository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val environment =
                environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val loaded = repository.get(tenant.id, adminPermissions())!!

            loaded.resourceGroups shouldHaveSize 1
            loaded.resourceGroups.single().id shouldBe resourceGroup.id
            loaded.environments shouldHaveSize 1
            loaded.environments.single().id shouldBe environment.id
        }
    }
