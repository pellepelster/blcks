package de.solidblocks.cloud.model.environments

import de.solidblocks.cloud.model.ModelRepositoryTest
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityHealthStatus
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

private fun randomName() = "e-" + UUID.randomUUID().toString().replace("-", "")

class EnvironmentsRepositoryTest
    @Autowired
    constructor(
        private val repository: EnvironmentsRepository,
        private val tenantsRepository: TenantsRepository,
        private val entityHealthRepository: EntityHealthRepository,
        private val entityStatusRepository: EntityStatusRepository,
        private val dsl: DSLContext,
    ) : ModelRepositoryTest(dsl) {
        @Test
        fun `get surfaces the latest health and status, defaulting to unknown`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val environment =
                repository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            repository.get(environment.id, adminPermissions())!!.let {
                it.health.status shouldBe EntityHealthStatus.unknown
                it.status.status shouldBe EntityStatus.unknown
            }

            entityHealthRepository.updateStatus(environment.id, EntityHealthStatus.healthy)
            entityStatusRepository.updateStatus(environment.id, EntityStatus.applyRunning)

            repository.get(environment.id, adminPermissions())!!.let {
                it.health.status shouldBe EntityHealthStatus.healthy
                it.status.status shouldBe EntityStatus.applyRunning
            }
        }

        @Test
        fun `create rejects a name that could forge an srn permission`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "*", "k", "k", false, adminPermissions())
            }
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "a:b", "k", "k", false, adminPermissions())
            }
        }

        @Test
        fun `create stores an environment and round-trips the encrypted ssh private key`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val name = randomName()

            val created =
                repository.create(
                    tenant = tenant.id,
                    name = name,
                    sshPrivateKey = "the-private-key",
                    sshPublicKey = "the-public-key",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            created.name shouldBe EnvironmentName(name)
            created.tenant.id shouldBe tenant.id
            created.sshPrivateKey shouldBe "the-private-key"
            created.sshPublicKey shouldBe "the-public-key"

            // The private key is encrypted at rest, not stored in plaintext.
            dsl
                .select(ENVIRONMENTS.SSH_PRIVATE_KEY)
                .from(ENVIRONMENTS)
                .where(ENVIRONMENTS.ID.eq(created.id.uuid))
                .fetchSingle()
                .value1() shouldNotBe "the-private-key"

            repository.get(created.id, adminPermissions())?.sshPrivateKey shouldBe "the-private-key"
            repository.get(tenant.id, name, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `creating a public default environment unsets the previous default for the tenant`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())

            val first = createEnvironment(tenant.id, publicDefault = true)
            repository.get(first.id, adminPermissions())?.publicDefault shouldBe true

            val second = createEnvironment(tenant.id, publicDefault = true)

            repository.get(first.id, adminPermissions())?.publicDefault shouldBe false
            repository.get(second.id, adminPermissions())?.publicDefault shouldBe true
            repository.hasPublic(adminPermissions()) shouldBe true
        }

        @Test
        fun `markDeleted hides the environment from the default listing`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val environment = createEnvironment(tenant.id, publicDefault = false)

            repository.markDeleted(environment.id, adminPermissions()) shouldBe true

            repository.get(environment.id, adminPermissions()).shouldBeNull()
            repository.getDeleted(environment.id, adminPermissions()).shouldNotBeNull()
            repository.list(tenant.id, adminPermissions()) shouldHaveSize 0
        }

        @Test
        fun `deleted but not cleaned environments are listed until marked cleaned`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val environment = createEnvironment(tenant.id, publicDefault = false)

            repository.markDeleted(environment.id, adminPermissions())
            repository.listDeletedNotCleaned(adminPermissions()).map { it.id } shouldBe listOf(environment.id)

            repository.markCleaned(environment.id, adminPermissions()) shouldBe true
            repository.listDeletedNotCleaned(adminPermissions()) shouldHaveSize 0
        }

        @Test
        fun `get by resource id and hasPublic reflect persisted state`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            repository.hasPublic(adminPermissions()) shouldBe false

            val environment = createEnvironment(tenant.id, publicDefault = true)

            repository.hasPublic(adminPermissions()) shouldBe true
            repository.get(environment.resourceId, adminPermissions())?.id shouldBe environment.id
        }

        @Test
        fun `get by name is ambiguous across tenants and must be scoped`() {
            val tenantA = tenantsRepository.create(randomName(), adminPermissions())
            val tenantB = tenantsRepository.create(randomName(), adminPermissions())
            val sharedName = "shared-env"
            val environmentA =
                repository.create(
                    tenant = tenantA.id,
                    name = sharedName,
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            repository.create(
                tenant = tenantB.id,
                name = sharedName,
                sshPrivateKey = "private",
                sshPublicKey = "public",
                publicDefault = false,
                permissions = adminPermissions(),
            )

            shouldThrow<IllegalStateException> {
                repository.get(EnvironmentName(sharedName), adminPermissions())
            }
            repository.get(tenantA.id, sharedName, adminPermissions())?.id shouldBe environmentA.id
        }

        @Test
        fun `empty permissions grant no visibility`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val environment = createEnvironment(tenant.id, publicDefault = false)

            repository.list(tenant.id, ResourcePermissions()) shouldHaveSize 0
            repository.get(environment.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `tenant scoped permissions only expose that tenant's environments`() {
            val acme = tenantsRepository.create("acme", adminPermissions())
            val globex = tenantsRepository.create("globex", adminPermissions())
            createEnvironment(acme.id, publicDefault = false)
            createEnvironment(globex.id, publicDefault = false)

            repository.list("srn:acme:*:*".parsePermissions()) shouldHaveSize 1
        }

        @Test
        fun `an environment scoped permission does not leak the same name from another tenant`() {
            val acme = tenantsRepository.create("acme", adminPermissions())
            val globex = tenantsRepository.create("globex", adminPermissions())
            val acmeProd =
                repository.create(
                    tenant = acme.id,
                    name = "prod",
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            repository.create(
                tenant = globex.id,
                name = "prod",
                sshPrivateKey = "private",
                sshPublicKey = "public",
                publicDefault = false,
                permissions = adminPermissions(),
            )

            repository.list("srn:acme:*:prod".parsePermissions()).map { it.id } shouldBe listOf(acmeProd.id)
        }

        @Test
        fun `a wildcard permission combined with a narrower one still grants everything`() {
            val acme = tenantsRepository.create("acme", adminPermissions())
            val globex = tenantsRepository.create("globex", adminPermissions())
            createEnvironment(acme.id, publicDefault = false)
            createEnvironment(globex.id, publicDefault = false)

            // The wildcard grant must not be swallowed when OR-combined with the tenant-scoped one.
            repository.list(listOf("srn:acme:*:*", "srn:*:*:*").parsePermissions()) shouldHaveSize 2
        }

        private fun createEnvironment(
            tenant: TenantId,
            publicDefault: Boolean,
        ) = repository.create(
            tenant = tenant,
            name = randomName(),
            sshPrivateKey = "private",
            sshPublicKey = "public",
            publicDefault = publicDefault,
            permissions = adminPermissions(),
        )
    }
