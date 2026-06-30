package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypesRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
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

private fun randomName() = "s-" + UUID.randomUUID().toString().replace("-", "")

@SpringBootTest(classes = [ModelTestConfiguration::class])
class ServersRepositoryTest
    @Autowired
    constructor(
        private val repository: ServersRepository,
        private val serverTypesRepository: ServerTypesRepository,
        private val providersRepository: ProvidersRepository,
        private val tenantsRepository: TenantsRepository,
        private val environmentsRepository: EnvironmentsRepository,
        private val dsl: DSLContext,
    ) {
        // Only servers (a leaf table) need clearing here; the parent tables this
        // test creates are cleaned by the other repository tests, which now also
        // clear servers first so its foreign keys never block their teardown.
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ACTIVITY_LOG).execute()
            dsl.deleteFrom(SERVERS).execute()
        }

        private fun createServerType() =
            serverTypesRepository.create(
                randomName(),
                providersRepository.create(randomName(), "libvirt", adminPermissions()).id,
                cpus = 2,
                memory = 4096,
                diskSize = 40,
                diskType = DiskType.SSD,
                adminPermissions(),
            )

        @Test
        fun `create persists a server referencing a server type, retrievable by id`() {
            val serverType = createServerType()

            val created = repository.create(serverType.id, tenant = null, environment = null, adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.serverType shouldBe serverType.id
            created.tenant.shouldBeNull()
            created.environment.shouldBeNull()
            created.status shouldBe ServerStatus.UNKNOWN

            val fetched = repository.get(created.id, adminPermissions()).shouldNotBeNull()
            fetched.serverType shouldBe serverType.id
            fetched.status shouldBe ServerStatus.UNKNOWN

            // round-trips by its public resource id too
            repository.get(created.resourceId, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create stores the optional tenant and environment references`() {
            val serverType = createServerType()
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val environment =
                environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val created = repository.create(serverType.id, tenant = tenant.id, environment = environment.id, adminPermissions())

            val fetched = repository.get(created.id, adminPermissions()).shouldNotBeNull()
            fetched.serverType shouldBe serverType.id
            fetched.tenant shouldBe tenant.id
            fetched.environment shouldBe environment.id
        }

        @Test
        fun `list filters by server type, tenant and environment`() {
            val typeA = createServerType()
            val typeB = createServerType()
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val environment =
                environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val scoped = repository.create(typeA.id, tenant = tenant.id, environment = environment.id, adminPermissions())
            repository.create(typeB.id, tenant = null, environment = null, adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2
            repository.list(typeA.id, adminPermissions()).map { it.id } shouldBe listOf(scoped.id)
            repository.list(tenant.id, adminPermissions()).map { it.id } shouldBe listOf(scoped.id)
            repository.list(environment.id, adminPermissions()).map { it.id } shouldBe listOf(scoped.id)
        }
    }
