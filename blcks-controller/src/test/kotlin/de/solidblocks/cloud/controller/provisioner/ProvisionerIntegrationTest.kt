package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.libvirt.LibvirtCleanupExtension
import de.solidblocks.provisioner.libvirt.LibvirtConfiguration
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.maps.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

// Drives the real libvirt provisioner, so it needs virsh on the host - like every other
// libvirt-backed test, it runs only with the integration tests.
@Tag("integration")
@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        LibvirtConfiguration::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class, LibvirtCleanupExtension::class)
class ProvisionerIntegrationTest
    @Autowired
    constructor(
        provisionerFactory: ProvisionerFactory,
        private val secretService: SecretService,
    ) {
        private val provisioner = provisionerFactory.provisioner()

        @Test
        fun `diff and apply flow`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server

            // What a server is created with: the key that opens it, and the identity it answers
            // with - both minted before the machine exists.
            val clientKey = SSHKeyUtils.ED25519.generate().toPem()
            val hostKey = SSHKeyUtils.ED25519.generate().toPem()
            secretService.create(
                SecretType.ServerSshPrivateKey,
                server.id,
                SSHKeyUtils.ED25519.privateKeyToOpenSsh(clientKey.privateKey),
            )
            secretService.create(
                SecretType.ServerSshPublicKey,
                server.id,
                SSHKeyUtils.ED25519.publicKeyToOpenSsh(clientKey.publicKey),
            )
            secretService.create(
                SecretType.ServerSshHostPrivateKey,
                server.id,
                SSHKeyUtils.ED25519.privateKeyToOpenSsh(hostKey.privateKey),
            )
            secretService.create(
                SecretType.ServerSshHostPublicKey,
                server.id,
                SSHKeyUtils.ED25519.publicKeyToOpenSsh(hostKey.publicKey),
            )

            val sshPrivateKey = SecretLookup(SecretType.ServerSshPrivateKey, server.id)
            val sshPublicKey = SecretLookup(SecretType.ServerSshPublicKey, server.id)
            val sshHostPrivateKey = SecretLookup(SecretType.ServerSshHostPrivateKey, server.id)
            val sshHostPublicKey = SecretLookup(SecretType.ServerSshHostPublicKey, server.id)

            val resource =
                LibvirtVm(
                    randomName("server"),
                    sshPrivateKey,
                    sshPublicKey,
                    sshHostPrivateKey,
                    sshHostPublicKey,
                    cpu = 1,
                    memory = 1,
                    disk = 4,
                )
            val rg = ResourceGroup(randomName("rg"), listOf(resource))

            val result = provisioner.diff(listOf(rg)).shouldBeInstanceOf<Success<Map<ResourceGroup, List<ResourceDiff>>>>()

            result.data shouldHaveSize 1
            val diffs = result.data[rg]!!
            diffs shouldHaveSize 1
            assertSoftly(diffs[0]) {
                it.status shouldBe missing
            }

            provisioner.apply(result.data)

            val resultAfterCreate =
                provisioner.diff(listOf(rg)).shouldBeInstanceOf<Success<Map<ResourceGroup, List<ResourceDiff>>>>()

            resultAfterCreate.data shouldHaveSize 1
            val diffsAfterCreate = resultAfterCreate.data[rg]!!
            diffsAfterCreate shouldHaveSize 1

            assertSoftly(diffsAfterCreate[0]) {
                it.status shouldBe up_to_date
            }
        }
    }
