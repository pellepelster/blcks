package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.controller.testsupport.BackendServiceTestWithRotatedKeys
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * The limit is pinned low rather than read from the test profile's raised number
 * (`application-test.yml`): a test of the limit has to reach it, and reaching a hundred would be
 * a hundred creates, each generating two root cas. The tests below count in
 * [SolidblocksLimitsConfiguration] all the same, so the number here is the only place it is
 * written.
 */
@BackendServiceTestWithRotatedKeys
@TestPropertySource(properties = ["solidblocks.limits.environments-per-tenant=3"])
class EnvironmentServiceTest
    @Autowired
    constructor(
        private val environmentService: EnvironmentService,
        private val limits: SolidblocksLimitsConfiguration,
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

            modelTestbed.secretsRepository.get(SecretType.EnvironmentBackupEncryptionKey, created.id)!!.generation shouldBe 1
            environmentService
                .backupEncryptionKey(created.id, adminPermissions())
                .shouldNotBeNull() shouldMatch "[0-9a-f]{64}"
        }

        @Test
        fun `create refuses a name a second environment of the tenant already has`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val name = randomName("environment")
            environmentService.create(tenant.id, name, publicDefault = false, permissions = adminPermissions())

            val exception =
                shouldThrow<ValidationErrorsException> {
                    environmentService.create(tenant.id, name, publicDefault = false, permissions = adminPermissions())
                }

            exception.errors.single().code shouldBe ErrorCodes.NAME_TAKEN
            // the same name in a second tenant is a different environment, so it is free there
            val other = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            environmentService.create(other.id, name, publicDefault = false, permissions = adminPermissions())
        }

        @Test
        fun `create refuses the environment past the tenant's limit`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            repeat(limits.environmentsPerTenant) {
                environmentService.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            }

            val exception =
                shouldThrow<ValidationErrorsException> {
                    environmentService.create(
                        tenant = tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    )
                }

            // no field: the limit is not a property of the name, so the console renders it above
            // the form rather than under the input
            exception.errors.single().code shouldBe ErrorCodes.LIMIT_REACHED
            exception.errors.single().field shouldBe ""
            environmentService.list(tenant.id, adminPermissions()) shouldHaveSize limits.environmentsPerTenant

            // a full tenant takes no environment whatever it is called, so the limit is reported
            // alone - a name error beside it would send the reader back to the input for nothing
            val invalidName =
                shouldThrow<ValidationErrorsException> {
                    environmentService.create(
                        tenant = tenant.id,
                        name = "Not_A_Name",
                        publicDefault = false,
                        permissions = adminPermissions(),
                    )
                }
            invalidName.errors.single().code shouldBe ErrorCodes.LIMIT_REACHED
        }

        @Test
        fun `a deleted environment frees its name and its slot for the next one`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val name = randomName("environment")

            val first =
                environmentService.create(tenant.id, name, publicDefault = false, permissions = adminPermissions())
            repeat(limits.environmentsPerTenant - 1) {
                environmentService.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            }

            environmentService.requestDeletion(first.id, adminPermissions()).shouldNotBeNull()
            environmentService.markDeleted(first, emptyList())

            // the tenant is back under its limit and the name is free, so the console can make the
            // environment again under the name the tenant knows it by
            val second =
                environmentService.create(tenant.id, name, publicDefault = false, permissions = adminPermissions())
            second.id shouldNotBe first.id

            // and the deleted one is gone from what the console lists
            environmentService.list(tenant.id, adminPermissions()).let { listed ->
                listed shouldHaveSize limits.environmentsPerTenant
                listed.map { it.id } shouldNotContain first.id
            }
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
