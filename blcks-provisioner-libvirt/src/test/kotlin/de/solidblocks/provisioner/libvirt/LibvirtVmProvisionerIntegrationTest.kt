package de.solidblocks.provisioner.libvirt

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestApplyContext
import de.solidblocks.cloud.api.TestDestroyContext
import de.solidblocks.cloud.api.TestDiffContext
import de.solidblocks.cloud.api.TestLookupContext
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.CoreConfiguration
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.lookup.SecretLookupProvider
import de.solidblocks.core.secret.SecretService
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.FilesystemBinaryStorage
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import java.nio.file.Files

private fun Result<ResourceDiff>.diffData(): ResourceDiff =
    when (this) {
        is Success<ResourceDiff> -> data
        is Error<ResourceDiff> -> throw AssertionError("expected diff to succeed but was error: $error")
    }

// CoreConfiguration's artifact service wants a BinaryStorage; artifacts play no
// role in these tests, so a throwaway store satisfies the wiring.
@TestConfiguration
open class LibvirtTestStorageConfiguration {
    @Bean
    open fun binaryStorage(): BinaryStorage = FilesystemBinaryStorage(Files.createTempDirectory("libvirt-test-storage-"))
}

@Tag("integration")
@SpringBootTest(
    classes = [
        LibvirtConfiguration::class,
        ModelTestConfiguration::class,
        CoreConfiguration::class,
        LibvirtTestStorageConfiguration::class,
    ],
)
@ExtendWith(LibvirtCleanupExtension::class)
@ExtendWith(ModelTestbedExtension::class)
open class LibvirtVmProvisionerIntegrationTest
    @Autowired
    constructor(
        private val provisioner: LibvirtVmProvisioner,
        private val secretService: SecretService,
        private val secretLookupProvider: SecretLookupProvider,
    ) {
        @Test
        fun `apply creates a running vm and diff tracks shape drift`(modelTestbed: ModelTestbed) =
            runBlocking {
                val fixture = modelTestbed.serviceFixture()

                val sshKey = SSHKeyUtils.ED25519.generate().toPem()
                secretService.create(
                    SecretType.ServerSshPrivateKey,
                    fixture.server.id,
                    SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshKey.privateKey),
                )
                secretService.create(
                    SecretType.ServerSshPublicKey,
                    fixture.server.id,
                    SSHKeyUtils.ED25519.publicKeyToOpenSsh(sshKey.publicKey),
                )

                // The identity the domain is to answer with, minted before it exists
                val sshHostKey = SSHKeyUtils.ED25519.generate().toPem()
                val hostPublicKeyOpenSsh = SSHKeyUtils.ED25519.publicKeyToOpenSsh(sshHostKey.publicKey)
                secretService.create(
                    SecretType.ServerSshHostPrivateKey,
                    fixture.server.id,
                    SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshHostKey.privateKey),
                )
                secretService.create(SecretType.ServerSshHostPublicKey, fixture.server.id, hostPublicKeyOpenSsh)

                val serverName = randomName("server")

                val sshPrivateKey = SecretLookup(SecretType.ServerSshPrivateKey, fixture.server.id)
                val sshPublicKey = SecretLookup(SecretType.ServerSshPublicKey, fixture.server.id)
                val sshHostPrivateKey = SecretLookup(SecretType.ServerSshHostPrivateKey, fixture.server.id)
                val sshHostPublicKey = SecretLookup(SecretType.ServerSshHostPublicKey, fixture.server.id)

                val resource =
                    LibvirtVm(
                        serverName,
                        sshPrivateKey,
                        sshPublicKey,
                        sshHostPrivateKey,
                        sshHostPublicKey,
                        cpu = 1,
                        memory = 1,
                        disk = 4,
                    )

                val applyContext = TestApplyContext(listOf(secretLookupProvider, provisioner))

                try {
                    provisioner.diff(resource, TestDiffContext).diffData().status shouldBe ResourceDiffStatus.missing

                    val applied = provisioner.apply(resource, applyContext)
                    applied.shouldBeInstanceOf<Success<LibvirtVmRuntime>>()
                    applied.data.running shouldBe true
                    val ipAddress = applied.data.ipAddress.shouldNotBeNull()

                    // The domain came up with the identity minted for it: a session that pins it
                    // opens, and one that pins anything else does not - which is the whole point
                    // of installing the host key rather than trusting the first key offered.
                    val clientKey = SSHKeyUtils.loadKey(SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshKey.privateKey))
                    SSHClient(
                        ipAddress,
                        clientKey,
                        HostVerification.Pinned(hostPublicKeyOpenSsh),
                        username = LibvirtWrapper.DEFAULT_USER,
                    ).use { it.command("true").exitCode shouldBe 0 }

                    val otherHostKey = SSHKeyUtils.ED25519.generate().toPem()
                    shouldThrow<Exception> {
                        SSHClient(
                            ipAddress,
                            clientKey,
                            HostVerification.Pinned(SSHKeyUtils.ED25519.publicKeyToOpenSsh(otherHostKey.publicKey)),
                            username = LibvirtWrapper.DEFAULT_USER,
                        ).close()
                    }

                    val runtime =
                        provisioner.lookup(
                            LibvirtVmLookup(
                                serverName,
                            ),
                            TestLookupContext,
                        )
                    runtime.shouldNotBeNull()
                    assertSoftly(runtime) {
                        cpu shouldBe 1
                        memory shouldBe 1
                        disk shouldBe 4
                    }

                    provisioner.diff(resource, TestDiffContext).diffData().status shouldBe ResourceDiffStatus.up_to_date

                    assertSoftly(
                        provisioner
                            .diff(
                                LibvirtVm(
                                    serverName,
                                    sshPrivateKey,
                                    sshPublicKey,
                                    sshHostPrivateKey,
                                    sshHostPublicKey,
                                    cpu = 2,
                                    memory = 2,
                                    disk = 8,
                                ),
                                TestDiffContext,
                            ).diffData(),
                    ) {
                        status shouldBe ResourceDiffStatus.has_changes
                        needsRecreate() shouldBe true
                        changes shouldHaveSize 3
                        val cpuChange = changes.single { it.name == "cpu" }
                        cpuChange.expectedValue shouldBe 2
                        cpuChange.actualValue shouldBe 1
                        cpuChange.triggersRecreate shouldBe true
                    }
                } finally {
                    provisioner.destroy(LibvirtVmLookup(serverName), TestDestroyContext) shouldBe true
                }

                provisioner.diff(resource, TestDiffContext).diffData().status shouldBe ResourceDiffStatus.missing
                provisioner.lookup(LibvirtVmLookup(serverName), TestLookupContext).shouldBeNull()
            }
    }
