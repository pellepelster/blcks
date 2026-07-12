package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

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
class EnvironmentServiceTest
    @Autowired
    constructor(
        private val environmentService: EnvironmentService,
    ) {
        @Test
        fun `create service`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val created =
                environmentService.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val privateKey = modelTestbed.secretsRepository.get(SecretType.EnvironmentSshPrivateKey, created.id)!!
            privateKey.secret.keyVersion shouldBe 2
            val privateKeyDecrypted = privateKey.secret.decrypt("the-rotated-key")
            privateKeyDecrypted shouldContain "BEGIN OPENSSH PRIVATE KEY"

            val publicKey = modelTestbed.secretsRepository.get(SecretType.EnvironmentSshPublicKey, created.id)!!
            publicKey.secret.keyVersion shouldBe 2
            val publicKeyDecrypted = publicKey.secret.decrypt("the-rotated-key")
            publicKeyDecrypted shouldStartWith "ssh-ed25519 AAAA"

            environmentService.sshPrivateKey(created.id, adminPermissions()) shouldBe privateKeyDecrypted
            environmentService.sshPublicKey(created.id, adminPermissions()) shouldBe publicKeyDecrypted
        }

        @Test
        fun `create stores a client and a server root ca key and certificate`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val created =
                environmentService.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            assertRootCa(
                modelTestbed,
                created,
                SecretType.EnvironmentClientCaPrivateKey,
                SecretType.EnvironmentClientCaCertificate,
                "client root ca",
            )
            environmentService.clientCaPrivateKey(created.id, adminPermissions()).shouldNotBeNull()
            environmentService.clientCaCertificate(created.id, adminPermissions()).shouldNotBeNull()

            assertRootCa(
                modelTestbed,
                created,
                SecretType.EnvironmentServerCaPrivateKey,
                SecretType.EnvironmentServerCaCertificate,
                "server root ca",
            )
            environmentService.serverCaPrivateKey(created.id, adminPermissions()).shouldNotBeNull()
            environmentService.serverCaCertificate(created.id, adminPermissions()).shouldNotBeNull()

            environmentService.clientCaCertificate(created.id, adminPermissions()) shouldNotBe
                environmentService.serverCaCertificate(created.id, adminPermissions())
        }

        private fun assertRootCa(
            modelTestbed: ModelTestbed,
            environment: EnvironmentEntity,
            privateKeyType: SecretType<EnvironmentId>,
            certificateType: SecretType<EnvironmentId>,
            expectedCommonNameSuffix: String,
        ) {
            val privateKey = modelTestbed.secretsRepository.get(privateKeyType, environment.id)!!
            privateKey.secret.decrypt("the-rotated-key") shouldStartWith "-----BEGIN EC PRIVATE KEY-----"

            val certificatePem = modelTestbed.secretsRepository.get(certificateType, environment.id)!!
            val certificatePemDecrypted = certificatePem.secret.decrypt("the-rotated-key")
            certificatePemDecrypted shouldStartWith "-----BEGIN CERTIFICATE-----"

            val certificate =
                CertificateFactory
                    .getInstance("X.509")
                    .generateCertificate(certificatePemDecrypted.byteInputStream()) as X509Certificate
            certificate.subjectX500Principal.name shouldContain environment.name.name
            certificate.subjectX500Principal.name shouldContain expectedCommonNameSuffix
            certificate.basicConstraints shouldBeGreaterThanOrEqual 0
            certificate.verify(certificate.publicKey)
        }

        @Test
        fun `create provisions an active backup encryption key`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val created =
                environmentService.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            modelTestbed.secretsRepository.get(SecretType.BackupEncryptionKey, created.id)!!.generation shouldBe 1
            environmentService
                .backupEncryptionKey(created.id, adminPermissions())
                .shouldNotBeNull() shouldMatch "[0-9a-f]{64}"
        }

        @Test
        fun `rotateBackupEncryptionKey keeps the old generation retrievable for old backups`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val created =
                environmentService.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            val originalKey = environmentService.backupEncryptionKey(created.id, adminPermissions())!!

            val generation = environmentService.rotateBackupEncryptionKey(created.id, adminPermissions())

            generation shouldBe 2
            environmentService.backupEncryptionKey(created.id, adminPermissions()) shouldNotBe originalKey
            environmentService.backupEncryptionKey(created.id, adminPermissions(), generation = 1) shouldBe originalKey
        }
    }
