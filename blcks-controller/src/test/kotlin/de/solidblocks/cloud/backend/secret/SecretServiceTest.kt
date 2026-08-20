package de.solidblocks.cloud.backend.secret

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
    properties = [
        "solidblocks.secret-keys.1=insecure-default-secret-key",
        "solidblocks.secret-keys.2=the-rotated-key",
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class SecretServiceTest
    @Autowired
    constructor(
        private val secretService: SecretService,
    ) {
        @Test
        fun `create encrypts with the active key version`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider

            secretService.create(SecretType.SharedHetznerApiKey, provider.id, "the-api-key")

            val stored = modelTestbed.secretsRepository.get(SecretType.SharedHetznerApiKey, provider.id)!!
            stored.secret.keyVersion shouldBe 2
            stored.secret.decrypt("the-rotated-key") shouldBe "the-api-key"

            secretService.get(SecretType.SharedHetznerApiKey, provider.id) shouldBe "the-api-key"
        }

        @Test
        fun `rotate encrypts the new generation with the active key and retires the previous one`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            modelTestbed.secretsRepository.create(
                SecretType.BackupEncryptionKey,
                environment.id,
                EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "old-backup-key"),
            )

            val rotated = secretService.rotate(SecretType.BackupEncryptionKey, environment.id, "new-backup-key")

            rotated.generation shouldBe 2
            rotated.retired.shouldBeNull()
            rotated.secret.keyVersion shouldBe 2
            rotated.secret.decrypt("the-rotated-key") shouldBe "new-backup-key"

            secretService.get(SecretType.BackupEncryptionKey, environment.id) shouldBe "new-backup-key"
            secretService.get(SecretType.BackupEncryptionKey, environment.id, generation = 1) shouldBe "old-backup-key"
        }

        @Test
        fun `get returns null when no secret exists for the scope`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider

            secretService.get(SecretType.SharedHetznerApiKey, provider.id).shouldBeNull()
            secretService.get(SecretType.SharedHetznerApiKey, provider.id, generation = 1).shouldBeNull()
        }

        @Test
        fun `get throws when the stored key version has no configured key`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            modelTestbed.secretsRepository.create(
                SecretType.SharedHetznerApiKey,
                provider.id,
                EncryptedSecret.encrypt("a-future-key", 3, "the-api-key"),
            )

            shouldThrow<IllegalStateException> {
                secretService.get(SecretType.SharedHetznerApiKey, provider.id)
            }
        }

        @Test
        fun `generations returns generation metadata newest first`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            secretService.create(SecretType.BackupEncryptionKey, environment.id, "key-1")
            secretService.rotate(SecretType.BackupEncryptionKey, environment.id, "key-2")
            secretService.rotate(SecretType.BackupEncryptionKey, environment.id, "key-3")

            val generations = secretService.generations(SecretType.BackupEncryptionKey, environment.id)

            generations.map { it.generation } shouldBe listOf(3, 2, 1)
            generations.first().retired.shouldBeNull()
            generations.drop(1).forEach { it.retired.shouldNotBeNull() }
        }

        @Test
        fun `rotateSecretKeys re-encrypts secrets still on an older key version and is idempotent`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            val stale =
                modelTestbed.secretsRepository.create(
                    SecretType.SharedHetznerApiKey,
                    provider.id,
                    EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "the-api-key"),
                )

            secretService.rotateSecretKeys()

            val rotated = modelTestbed.secretsRepository.get(SecretType.SharedHetznerApiKey, provider.id)!!
            rotated.secret.keyVersion shouldBe 2
            rotated.secret.decrypt("the-rotated-key") shouldBe "the-api-key"
            rotated.generation shouldBe stale.generation

            secretService.rotateSecretKeys()
            modelTestbed.secretsRepository.get(SecretType.SharedHetznerApiKey, provider.id)!!.secret shouldBe rotated.secret
        }

        @Test
        fun `rotateSecretKeys skips a secret it cannot decrypt and still rotates the rest`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            val provider = modelTestbed.providerFixture().provider
            // Claims key version 1 but was encrypted with a different key, so decryption fails.
            val corrupt =
                modelTestbed.secretsRepository.create(
                    SecretType.EnvironmentSshPrivateKey,
                    environment.id,
                    EncryptedSecret.encrypt("not-the-version-1-key", 1, "the-private-key"),
                )
            modelTestbed.secretsRepository.create(
                SecretType.SharedHetznerApiKey,
                provider.id,
                EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "the-api-key"),
            )

            secretService.rotateSecretKeys()

            modelTestbed.secretsRepository
                .get(SecretType.EnvironmentSshPrivateKey, environment.id)!!
                .secret shouldBe corrupt.secret
            modelTestbed.secretsRepository
                .get(SecretType.SharedHetznerApiKey, provider.id)!!
                .secret.keyVersion shouldBe 2
        }

        @Test
        fun `rotateSecretKeys skips a secret with an unconfigured key version and still rotates the rest`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            val provider = modelTestbed.providerFixture().provider
            // Key version 0 is below the active version but has no key configured.
            val orphaned =
                modelTestbed.secretsRepository.create(
                    SecretType.EnvironmentSshPrivateKey,
                    environment.id,
                    EncryptedSecret.encrypt("a-key-that-is-not-configured", 0, "the-private-key"),
                )
            modelTestbed.secretsRepository.create(
                SecretType.SharedHetznerApiKey,
                provider.id,
                EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "the-api-key"),
            )

            secretService.rotateSecretKeys()

            modelTestbed.secretsRepository
                .get(SecretType.EnvironmentSshPrivateKey, environment.id)!!
                .secret shouldBe orphaned.secret
            modelTestbed.secretsRepository
                .get(SecretType.SharedHetznerApiKey, provider.id)!!
                .secret.keyVersion shouldBe 2
        }

        @Test
        fun `rotateSecretKeys re-encrypts retired backup key generations so old backups stay decryptable`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            modelTestbed.secretsRepository.create(
                SecretType.BackupEncryptionKey,
                environment.id,
                EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "old-backup-key"),
            )
            modelTestbed.secretsRepository.rotate(
                SecretType.BackupEncryptionKey,
                environment.id,
                EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "new-backup-key"),
            )

            secretService.rotateSecretKeys()

            val retired = modelTestbed.secretsRepository.get(SecretType.BackupEncryptionKey, environment.id, generation = 1)!!
            retired.secret.keyVersion shouldBe 2
            secretService.get(SecretType.BackupEncryptionKey, environment.id, generation = 1) shouldBe "old-backup-key"
            secretService.get(SecretType.BackupEncryptionKey, environment.id) shouldBe "new-backup-key"
        }
    }
