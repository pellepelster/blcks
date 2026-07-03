package de.solidblocks.cloud.model.secrets

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import de.solidblocks.cloud.model.encryptedWithDefaultKey
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class SecretsRepositoryTest
    @Autowired
    constructor(
        private val repository: SecretsRepository,
    ) {
        @Test
        fun `create stores an encrypted secret at rest and round-trips it`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment

            val created =
                repository.create(
                    SecretType.EnvironmentSshPrivateKey,
                    environment.id,
                    encryptedWithDefaultKey("the-private-key"),
                )

            created.type shouldBe SecretType.EnvironmentSshPrivateKey
            created.scope shouldBe environment.id
            created.generation shouldBe 1
            created.retired.shouldBeNull()
            created.secret.keyVersion shouldBe 1
            created.secret.decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "the-private-key"

            // The secret is encrypted at rest, not stored in plaintext.
            modelTestbed.dsl
                .select(SECRETS.CIPHERTEXT)
                .from(SECRETS)
                .where(SECRETS.ID.eq(created.id.uuid))
                .fetchSingle()
                .value1() shouldNotBe "the-private-key"

            repository
                .get(SecretType.EnvironmentSshPrivateKey, environment.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "the-private-key"
        }

        @Test
        fun `create rejects a second active secret for the same name and scope`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            repository.create(SecretType.EnvironmentSshPrivateKey, environment.id, encryptedWithDefaultKey("first"))

            shouldThrow<DataAccessException> {
                repository.create(SecretType.EnvironmentSshPrivateKey, environment.id, encryptedWithDefaultKey("second"))
            }
        }

        @Test
        fun `rotate retires the previous generation and keeps history for history-retaining types`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            repository.create(SecretType.BackupEncryptionKey, environment.id, encryptedWithDefaultKey("old-key"))

            val rotated = repository.rotate(SecretType.BackupEncryptionKey, environment.id, encryptedWithDefaultKey("new-key"))

            rotated.generation shouldBe 2
            rotated.retired.shouldBeNull()

            repository.listGenerations(SecretType.BackupEncryptionKey, environment.id) shouldHaveSize 2
            repository
                .get(SecretType.BackupEncryptionKey, environment.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "new-key"
        }

        @Test
        fun `get by generation returns retired generations`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            repository.create(SecretType.BackupEncryptionKey, environment.id, encryptedWithDefaultKey("old-key"))
            repository.rotate(SecretType.BackupEncryptionKey, environment.id, encryptedWithDefaultKey("new-key"))

            val retired = repository.get(SecretType.BackupEncryptionKey, environment.id, generation = 1).shouldNotBeNull()
            retired.retired.shouldNotBeNull()
            retired.secret.decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "old-key"
        }

        @Test
        fun `rotate keeps only the latest generation for latest-only types`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            repository.create(SecretType.ProviderApiKey, provider.id, encryptedWithDefaultKey("old-key"))

            val rotated = repository.rotate(SecretType.ProviderApiKey, provider.id, encryptedWithDefaultKey("new-key"))

            rotated.generation shouldBe 2
            repository.listGenerations(SecretType.ProviderApiKey, provider.id) shouldHaveSize 1
            repository
                .get(SecretType.ProviderApiKey, provider.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "new-key"
        }

        @Test
        fun `rotate on a scope without an existing secret creates generation 1`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider

            val created = repository.rotate(SecretType.ProviderApiKey, provider.id, encryptedWithDefaultKey("api-key"))

            created.generation shouldBe 1
            created.retired.shouldBeNull()
        }

        @Test
        fun `reEncrypt replaces the secret only when the expected key version matches`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            val created =
                repository.create(SecretType.EnvironmentSshPrivateKey, environment.id, encryptedWithDefaultKey("private"))

            repository.reEncrypt(
                created.id,
                expectedKeyVersion = 1,
                secret = EncryptedSecret.encrypt("new-key", 2, "private"),
            ) shouldBe true

            val reEncrypted = repository.get(SecretType.EnvironmentSshPrivateKey, environment.id)!!
            reEncrypted.secret.keyVersion shouldBe 2
            reEncrypted.secret.decrypt("new-key") shouldBe "private"
            reEncrypted.generation shouldBe created.generation

            repository.reEncrypt(
                created.id,
                expectedKeyVersion = 1,
                secret = EncryptedSecret.encrypt("other-key", 3, "private"),
            ) shouldBe false
            repository.get(SecretType.EnvironmentSshPrivateKey, environment.id)!!.secret shouldBe reEncrypted.secret
        }

        @Test
        fun `the same secret name is isolated between two scope entities`(modelTestbed: ModelTestbed) {
            val environmentA = modelTestbed.tenantFixture().environment
            val environmentB = modelTestbed.tenantFixture().environment
            repository.create(SecretType.BackupEncryptionKey, environmentA.id, encryptedWithDefaultKey("key-a"))
            repository.create(SecretType.BackupEncryptionKey, environmentB.id, encryptedWithDefaultKey("key-b"))

            repository
                .get(SecretType.BackupEncryptionKey, environmentA.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "key-a"
            repository
                .get(SecretType.BackupEncryptionKey, environmentB.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "key-b"
        }

        @Test
        fun `the schema rejects a secret scoped to more than one entity`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val secret = encryptedWithDefaultKey("the-secret")

            shouldThrow<DataAccessException> {
                modelTestbed.dsl
                    .insertInto(SECRETS)
                    .columns(
                        SECRETS.ID,
                        SECRETS.NAME,
                        SECRETS.ENVIRONMENT,
                        SECRETS.SERVER,
                        SECRETS.GENERATION,
                        SECRETS.CIPHERTEXT,
                        SECRETS.SALT,
                        SECRETS.KEY_VERSION,
                        SECRETS.CREATED,
                    ).values(
                        ModelConstants.newId(),
                        SecretType.ServerSshPrivateKey.secretName,
                        fixture.environment.id.uuid,
                        fixture.server.id.uuid,
                        1,
                        secret.ciphertext,
                        secret.salt,
                        secret.keyVersion,
                        ModelConstants.modelNow(),
                    ).execute()
            }
        }

        @Test
        fun `listByKeyVersionBelow returns active and retired secrets on older key versions`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            repository.create(SecretType.BackupEncryptionKey, environment.id, encryptedWithDefaultKey("old-key"))
            repository.rotate(SecretType.BackupEncryptionKey, environment.id, encryptedWithDefaultKey("new-key"))

            repository.listByKeyVersionBelow(1) shouldHaveSize 0
            repository.listByKeyVersionBelow(2) shouldHaveSize 2
        }
    }
