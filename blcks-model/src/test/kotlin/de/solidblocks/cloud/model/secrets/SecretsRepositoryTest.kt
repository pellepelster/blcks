package de.solidblocks.cloud.model.secrets

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import de.solidblocks.base.entities.SecretId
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
            repository.create(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("old-key"))

            val rotated = repository.rotate(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("new-key"))

            rotated.generation shouldBe 2
            rotated.retired.shouldBeNull()

            repository.listGenerations(SecretType.EnvironmentBackupEncryptionKey, environment.id) shouldHaveSize 2
            repository
                .get(SecretType.EnvironmentBackupEncryptionKey, environment.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "new-key"
        }

        @Test
        fun `get by generation returns retired generations`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            repository.create(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("old-key"))
            repository.rotate(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("new-key"))

            val retired = repository.get(SecretType.EnvironmentBackupEncryptionKey, environment.id, generation = 1).shouldNotBeNull()
            retired.retired.shouldNotBeNull()
            retired.secret.decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "old-key"
        }

        @Test
        fun `rotate keeps only the latest generation for latest-only types`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            repository.create(SecretType.SharedHetznerApiKey, provider.id, encryptedWithDefaultKey("old-key"))

            val rotated = repository.rotate(SecretType.SharedHetznerApiKey, provider.id, encryptedWithDefaultKey("new-key"))

            rotated.generation shouldBe 2
            repository.listGenerations(SecretType.SharedHetznerApiKey, provider.id) shouldHaveSize 1
            repository
                .get(SecretType.SharedHetznerApiKey, provider.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "new-key"
        }

        @Test
        fun `rotate on a scope without an existing secret creates generation 1`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider

            val created = repository.rotate(SecretType.SharedHetznerApiKey, provider.id, encryptedWithDefaultKey("api-key"))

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
            repository.create(SecretType.EnvironmentBackupEncryptionKey, environmentA.id, encryptedWithDefaultKey("key-a"))
            repository.create(SecretType.EnvironmentBackupEncryptionKey, environmentB.id, encryptedWithDefaultKey("key-b"))

            repository
                .get(SecretType.EnvironmentBackupEncryptionKey, environmentA.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "key-a"
            repository
                .get(SecretType.EnvironmentBackupEncryptionKey, environmentB.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "key-b"
        }

        @Test
        fun `the same secret name is isolated between different scope entity types`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            repository.create(SecretType.EnvironmentSshPrivateKey, fixture.environment.id, encryptedWithDefaultKey("environment-key"))
            repository.create(SecretType.ServerSshPrivateKey, fixture.server.id, encryptedWithDefaultKey("server-key"))

            val environmentSecret = repository.get(SecretType.EnvironmentSshPrivateKey, fixture.environment.id)!!
            environmentSecret.type shouldBe SecretType.EnvironmentSshPrivateKey
            environmentSecret.scope shouldBe fixture.environment.id
            environmentSecret.secret.decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "environment-key"

            val serverSecret = repository.get(SecretType.ServerSshPrivateKey, fixture.server.id)!!
            serverSecret.type shouldBe SecretType.ServerSshPrivateKey
            serverSecret.scope shouldBe fixture.server.id
            serverSecret.secret.decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "server-key"
        }

        @Test
        fun `service environment scoped secrets round-trip and rotate`(modelTestbed: ModelTestbed) {
            val serviceEnvironment = modelTestbed.serviceFixture().serviceEnvironment

            val created = repository.create(SecretType.PagesAccessKey, serviceEnvironment.id, encryptedWithDefaultKey("the-access-key"))
            created.type shouldBe SecretType.PagesAccessKey
            created.scope shouldBe serviceEnvironment.id

            repository
                .get(SecretType.PagesAccessKey, serviceEnvironment.id)!!
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "the-access-key"

            val rotated = repository.rotate(SecretType.PagesAccessKey, serviceEnvironment.id, encryptedWithDefaultKey("new-access-key"))
            rotated.generation shouldBe 2

            // The retired generation stays: a deployment pins the generation it rolled out with
            // (see DeploymentSecretsRepository), and it has to stay readable after a rotation.
            repository.listGenerations(SecretType.PagesAccessKey, serviceEnvironment.id) shouldHaveSize 2
            repository
                .get(SecretType.PagesAccessKey, serviceEnvironment.id, generation = 1)
                .shouldNotBeNull()
                .secret
                .decrypt(INSECURE_DEFAULT_SECRET_KEY) shouldBe "the-access-key"
        }

        @Test
        fun `get returns null when no secret exists for the scope`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment

            repository.get(SecretType.EnvironmentSshPrivateKey, environment.id).shouldBeNull()
            repository.get(SecretType.EnvironmentSshPrivateKey, environment.id, generation = 1).shouldBeNull()
        }

        @Test
        fun `get by generation returns null for deleted generations of latest-only types`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            repository.create(SecretType.SharedHetznerApiKey, provider.id, encryptedWithDefaultKey("old-key"))
            repository.rotate(SecretType.SharedHetznerApiKey, provider.id, encryptedWithDefaultKey("new-key"))

            repository.get(SecretType.SharedHetznerApiKey, provider.id, generation = 1).shouldBeNull()
            repository.get(SecretType.SharedHetznerApiKey, provider.id, generation = 2).shouldNotBeNull()
        }

        @Test
        fun `rotate does not reuse generation numbers deleted for latest-only types`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            repository.create(SecretType.SharedHetznerApiKey, provider.id, encryptedWithDefaultKey("key-1"))
            repository.rotate(SecretType.SharedHetznerApiKey, provider.id, encryptedWithDefaultKey("key-2"))

            val rotated = repository.rotate(SecretType.SharedHetznerApiKey, provider.id, encryptedWithDefaultKey("key-3"))

            rotated.generation shouldBe 3
            repository.listGenerations(SecretType.SharedHetznerApiKey, provider.id) shouldHaveSize 1
        }

        @Test
        fun `listGenerations returns generations newest first`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            repository.create(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("key-1"))
            repository.rotate(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("key-2"))
            repository.rotate(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("key-3"))

            repository
                .listGenerations(SecretType.EnvironmentBackupEncryptionKey, environment.id)
                .map { it.generation } shouldBe listOf(3, 2, 1)
        }

        @Test
        fun `reEncrypt returns false for an unknown secret id`() {
            repository.reEncrypt(
                SecretId(ModelConstants.newId()),
                expectedKeyVersion = 1,
                secret = EncryptedSecret.encrypt("new-key", 2, "private"),
            ) shouldBe false
        }

        @Test
        fun `the schema rejects a secret without a scope entity`(modelTestbed: ModelTestbed) {
            val secret = encryptedWithDefaultKey("the-secret")

            shouldThrow<DataAccessException> {
                modelTestbed.dsl
                    .insertInto(SECRETS)
                    .columns(
                        SECRETS.ID,
                        SECRETS.NAME,
                        SECRETS.GENERATION,
                        SECRETS.CIPHERTEXT,
                        SECRETS.SALT,
                        SECRETS.KEY_VERSION,
                        SECRETS.CREATED,
                    ).values(
                        ModelConstants.newId(),
                        SecretType.SharedHetznerApiKey.secretName,
                        1,
                        secret.ciphertext,
                        secret.salt,
                        secret.keyVersion,
                        ModelConstants.modelNow(),
                    ).execute()
            }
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
            repository.create(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("old-key"))
            repository.rotate(SecretType.EnvironmentBackupEncryptionKey, environment.id, encryptedWithDefaultKey("new-key"))

            repository.listByKeyVersionBelow(1) shouldHaveSize 0
            repository.listByKeyVersionBelow(2) shouldHaveSize 2
        }
    }
