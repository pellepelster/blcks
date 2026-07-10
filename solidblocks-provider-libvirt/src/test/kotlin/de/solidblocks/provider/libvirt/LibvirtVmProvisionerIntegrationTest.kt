package de.solidblocks.provider.libvirt

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.CoreConfiguration
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.lookup.SecretRuntime
import de.solidblocks.core.secret.SecretService
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

private fun Result<ResourceDiff>.diffData(): ResourceDiff =
    when (this) {
        is Success<ResourceDiff> -> data
        is Error<ResourceDiff> -> throw AssertionError("expected diff to succeed but was error: $error")
    }

// @Tag("integration")
@SpringBootTest(
    classes = [
        LibvirtConfiguration::class,
        ModelTestConfiguration::class,
        CoreConfiguration::class,
    ],
)
@ExtendWith(LibvirtCleanupExtension::class)
@ExtendWith(ModelTestbedExtension::class)
open class LibvirtVmProvisionerIntegrationTest
    @Autowired
    constructor(
        private val provisioner: LibvirtVmProvisioner,
        private val secretService: SecretService,
    ) {
        private val lookupContext = object : ProvisionerLookupContext {}

        private val diffContext = object : ProvisionerDiffContext {}
        private val destroyContext = object : ProvisionerDestroyContext {}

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

                val serverName = randomName("server")

                val sshPrivateKey =
                    SecretLookup(
                        SecretType.EnvironmentSshPrivateKey,
                        fixture.tenant.environments
                            .single()
                            .id,
                    )
                val sshPublicKey =
                    SecretLookup(
                        SecretType.EnvironmentSshPublicKey,
                        fixture.tenant.environments
                            .single()
                            .id,
                    )

                val resource =
                    LibvirtVm(
                        serverName,
                        sshPrivateKey,
                        sshPublicKey,
                        cpu = 1,
                        memory = 1,
                        disk = 4,
                    )

                val applyContext =
                    object : ProvisionerApplyContext {
                        override fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(
                            lookup: ResourceLookupType,
                        ): RuntimeType? =
                            when (lookup) {
                                is SecretLookup<*> -> {
                                    when (lookup.type) {
                                        SecretType.EnvironmentSshPrivateKey ->
                                            SecretRuntime(SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshKey.privateKey))

                                        SecretType.EnvironmentSshPublicKey ->
                                            SecretRuntime(SSHKeyUtils.ED25519.publicKeyToOpenSsh(sshKey.publicKey))

                                        else -> TODO("Not yet implemented")
                                    }
                                }

                                else -> TODO("Not yet implemented")
                            } as RuntimeType?
                    }

                try {
                    provisioner.diff(resource, diffContext).diffData().status shouldBe ResourceDiffStatus.missing

                    val applied = provisioner.apply(resource, applyContext)
                    applied.shouldBeInstanceOf<Success<LibvirtVmRuntime>>()
                    applied.data.running shouldBe true
                    applied.data.ip.shouldNotBeNull()

                    val runtime =
                        provisioner.lookup(
                            LibvirtVmLookup(
                                serverName,
                            ),
                            lookupContext,
                        )
                    runtime.shouldNotBeNull()
                    assertSoftly(runtime) {
                        cpu shouldBe 1
                        memory shouldBe 1
                        disk shouldBe 4
                    }

                    provisioner.diff(resource, diffContext).diffData().status shouldBe ResourceDiffStatus.up_to_date

                    assertSoftly(
                        provisioner
                            .diff(
                                LibvirtVm(
                                    serverName,
                                    sshPrivateKey,
                                    sshPublicKey,
                                    cpu = 2,
                                    memory = 2,
                                    disk = 8,
                                ),
                                diffContext,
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
                    provisioner.destroy(LibvirtVmLookup(serverName), destroyContext) shouldBe true
                }

                provisioner.diff(resource, diffContext).diffData().status shouldBe ResourceDiffStatus.missing
                provisioner.lookup(LibvirtVmLookup(serverName), lookupContext).shouldBeNull()
            }
    }
