package de.solidblocks.cloud.backend.secret

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import de.solidblocks.cloud.backend.BackendTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.secrets.SecretType
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendTestConfiguration::class,
        SecretService::class,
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

            secretService.create(SecretType.ProviderApiKey, provider.id, "the-api-key")

            val stored = modelTestbed.secretsRepository.get(SecretType.ProviderApiKey, provider.id)!!
            stored.secret.keyVersion shouldBe 2
            stored.secret.decrypt("the-rotated-key") shouldBe "the-api-key"

            secretService.get(SecretType.ProviderApiKey, provider.id) shouldBe "the-api-key"
        }

        @Test
        fun `rotateSecretKeys re-encrypts secrets still on an older key version and is idempotent`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            val stale =
                modelTestbed.secretsRepository.create(
                    SecretType.ProviderApiKey,
                    provider.id,
                    EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "the-api-key"),
                )

            secretService.rotateSecretKeys()

            val rotated = modelTestbed.secretsRepository.get(SecretType.ProviderApiKey, provider.id)!!
            rotated.secret.keyVersion shouldBe 2
            rotated.secret.decrypt("the-rotated-key") shouldBe "the-api-key"
            rotated.generation shouldBe stale.generation

            secretService.rotateSecretKeys()
            modelTestbed.secretsRepository.get(SecretType.ProviderApiKey, provider.id)!!.secret shouldBe rotated.secret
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
                SecretType.ProviderApiKey,
                provider.id,
                EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "the-api-key"),
            )

            secretService.rotateSecretKeys()

            modelTestbed.secretsRepository
                .get(SecretType.EnvironmentSshPrivateKey, environment.id)!!
                .secret shouldBe corrupt.secret
            modelTestbed.secretsRepository
                .get(SecretType.ProviderApiKey, provider.id)!!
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
