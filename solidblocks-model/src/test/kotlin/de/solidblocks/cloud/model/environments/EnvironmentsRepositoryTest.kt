package de.solidblocks.cloud.model.environments

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.encryptedWithDefaultKey
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class EnvironmentsRepositoryTest
    @Autowired
    constructor(
        private val repository: EnvironmentsRepository,
        private val entityHealthRepository: EntityHealthRepository,
        private val entityStatusRepository: EntityStatusRepository,
        private val dsl: DSLContext,
    ) {
        @Test
        fun `get surfaces the latest health and status, defaulting to unknown`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val environment =
                repository.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    sshPrivateKey = encryptedWithDefaultKey("private"),
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            repository.get(environment.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.unknown
                it.status.status shouldBe EntityStatus.unknown
            }

            entityHealthRepository.updateStatus(environment.id, HealthStatus.healthy)
            entityStatusRepository.updateStatus(environment.id, EntityStatus.applyRunning)

            repository.get(environment.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.healthy
                it.status.status shouldBe EntityStatus.applyRunning
            }
        }

        @Test
        fun `create rejects a name that could forge an srn permission`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "*", encryptedWithDefaultKey("k"), "k", false, adminPermissions())
            }
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "a:b", encryptedWithDefaultKey("k"), "k", false, adminPermissions())
            }
        }

        @Test
        fun `create stores an environment and round-trips the encrypted ssh private key`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val name = randomName("environment")

            val created =
                repository.create(
                    tenant = tenant.id,
                    name = name,
                    sshPrivateKey = encryptedWithDefaultKey("the-private-key"),
                    sshPublicKey = "the-public-key",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            created.name shouldBe EnvironmentName(name)
            created.tenant.id shouldBe tenant.id
            created.sshPrivateKey.keyVersion shouldBe 1
            created.sshPrivateKey.decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "the-private-key"
            created.sshPublicKey shouldBe "the-public-key"

            // The private key is encrypted at rest, not stored in plaintext.
            modelTestbed.dsl
                .select(ENVIRONMENTS.SSH_PRIVATE_KEY, ENVIRONMENTS.SSH_PRIVATE_KEY_VERSION)
                .from(ENVIRONMENTS)
                .where(ENVIRONMENTS.ID.eq(created.id.uuid))
                .fetchSingle()
                .let {
                    it.value1() shouldNotBe "the-private-key"
                    it.value2() shouldBe 1
                }

            repository
                .get(created.id, adminPermissions())!!
                .sshPrivateKey
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "the-private-key"
            repository.get(tenant.id, name, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `updateSshPrivateKey replaces the secret only when the expected key version matches`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val created = createEnvironment(tenant.id, publicDefault = false)

            repository.updateSshPrivateKey(
                created.id,
                expectedKeyVersion = 1,
                sshPrivateKey = EncryptedSecret.encrypt("new-key", 2, "private"),
            ) shouldBe true

            val rotated = repository.get(created.id, adminPermissions())!!.sshPrivateKey
            rotated.keyVersion shouldBe 2
            rotated.decrypt("new-key") shouldBe "private"

            repository.updateSshPrivateKey(
                created.id,
                expectedKeyVersion = 1,
                sshPrivateKey = EncryptedSecret.encrypt("other-key", 3, "private"),
            ) shouldBe false
            repository.get(created.id, adminPermissions())!!.sshPrivateKey shouldBe rotated
        }

        @Test
        fun `creating a public default environment unsets the previous default for the tenant`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val first = createEnvironment(tenant.id, publicDefault = true)
            repository.get(first.id, adminPermissions())?.publicDefault shouldBe true

            val second = createEnvironment(tenant.id, publicDefault = true)

            repository.get(first.id, adminPermissions())?.publicDefault shouldBe false
            repository.get(second.id, adminPermissions())?.publicDefault shouldBe true
            repository.hasPublic(adminPermissions()) shouldBe true
        }

        @Test
        fun `the schema rejects a second public default environment per tenant`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            createEnvironment(tenant.id, publicDefault = true)
            val second = createEnvironment(tenant.id, publicDefault = false)

            shouldThrow<DataAccessException> {
                dsl
                    .update(ENVIRONMENTS)
                    .set(ENVIRONMENTS.PUBLIC_DEFAULT, true)
                    .where(ENVIRONMENTS.ID.eq(second.id.uuid))
                    .execute()
            }
        }

        @Test
        fun `get by resource id and hasPublic reflect persisted state`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            repository.hasPublic(adminPermissions()) shouldBe false

            val environment = createEnvironment(tenant.id, publicDefault = true)

            repository.hasPublic(adminPermissions()) shouldBe true
            repository.get(environment.resourceId, adminPermissions())?.id shouldBe environment.id
        }

        @Test
        fun `get by name is ambiguous across tenants and must be scoped`(modelTestbed: ModelTestbed) {
            val tenantA = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val tenantB = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val sharedName = "shared-env"
            val environmentA =
                repository.create(
                    tenant = tenantA.id,
                    name = sharedName,
                    sshPrivateKey = encryptedWithDefaultKey("private"),
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            repository.create(
                tenant = tenantB.id,
                name = sharedName,
                sshPrivateKey = encryptedWithDefaultKey("private"),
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
        fun `empty permissions grant no visibility`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val environment = createEnvironment(tenant.id, publicDefault = false)

            repository.list(tenant.id, ResourcePermissions()) shouldHaveSize 0
            repository.get(environment.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `tenant scoped permissions only expose that tenant's environments`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
            createEnvironment(acme.id, publicDefault = false)
            createEnvironment(globex.id, publicDefault = false)

            repository.list("srn:acme:*:*".parsePermissions()) shouldHaveSize 1
        }

        @Test
        fun `an environment scoped permission does not leak the same name from another tenant`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
            val acmeProd =
                repository.create(
                    tenant = acme.id,
                    name = "prod",
                    sshPrivateKey = encryptedWithDefaultKey("private"),
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            repository.create(
                tenant = globex.id,
                name = "prod",
                sshPrivateKey = encryptedWithDefaultKey("private"),
                sshPublicKey = "public",
                publicDefault = false,
                permissions = adminPermissions(),
            )

            repository.list("srn:acme:*:prod".parsePermissions()).map { it.id } shouldBe listOf(acmeProd.id)
        }

        @Test
        fun `a wildcard permission combined with a narrower one still grants everything`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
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
            name = randomName("environment"),
            sshPrivateKey = encryptedWithDefaultKey("private"),
            sshPublicKey = "public",
            publicDefault = publicDefault,
            permissions = adminPermissions(),
        )
    }
