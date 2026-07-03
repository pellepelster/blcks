package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import de.solidblocks.cloud.backend.BackendTestConfiguration
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendTestConfiguration::class,
        EnvironmentService::class,
        ActivityLogService::class,
        UserService::class,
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
        fun `create encrypts the ssh private key with the active key version`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val created =
                environmentService.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    sshPrivateKey = "the-private-key",
                    sshPublicKey = "the-public-key",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val stored = modelTestbed.environmentsRepository.get(created.id, adminPermissions())!!.sshPrivateKey
            stored.keyVersion shouldBe 2
            stored.decrypt("the-rotated-key") shouldBe "the-private-key"
        }

        @Test
        fun `rotateSshPrivateKeys re-encrypts environments still on an older key version`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val stale =
                modelTestbed.environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    sshPrivateKey = EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, "the-private-key"),
                    sshPublicKey = "the-public-key",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            environmentService.rotateSshPrivateKeys()

            val rotated = modelTestbed.environmentsRepository.get(stale.id, adminPermissions())!!.sshPrivateKey
            rotated.keyVersion shouldBe 2
            rotated.decrypt("the-rotated-key") shouldBe "the-private-key"

            environmentService.rotateSshPrivateKeys()
            modelTestbed.environmentsRepository.get(stale.id, adminPermissions())!!.sshPrivateKey shouldBe rotated
        }
    }
