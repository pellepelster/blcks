package de.solidblocks.provisioner.ansible

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestDestroyContext
import de.solidblocks.cloud.api.TestLookupContext
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.lookup.SecretRuntime
import de.solidblocks.provisioner.libvirt.LibvirtCleanupExtension
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.provisioner.libvirt.LibvirtVmProvisioner
import de.solidblocks.provisioner.libvirt.LibvirtVmRuntime
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.sql.DriverManager
import java.util.Properties
import java.util.UUID

@ExtendWith(LibvirtCleanupExtension::class)
@Tag("integration")
class AnsibleRolesProvisionerIntegrationTest {
    private val libvirtProvisioner = LibvirtVmProvisioner(LibvirtWrapper())
    private val provisioner = AnsibleRolesProvisioner(Ansible(), SshRoleMarkerReader())

    @Test
    fun `applies postgres role to a provisioned vm`() {
        runBlocking {
            val sshKey = SSHKeyUtils.ED25519.generate().toPem()
            // the identity the domain is given at creation and every run to it pins
            val sshHostKey = SSHKeyUtils.ED25519.generate().toPem()
            val serverId = ServerId(UUID.randomUUID())

            val vm =
                LibvirtVm(
                    randomName("server"),
                    SecretLookup(SecretType.ServerSshPrivateKey, serverId),
                    SecretLookup(SecretType.ServerSshPublicKey, serverId),
                    SecretLookup(SecretType.ServerSshHostPrivateKey, serverId),
                    SecretLookup(SecretType.ServerSshHostPublicKey, serverId),
                    cpu = 1,
                    memory = 1,
                    disk = 4,
                )

            // one context for both: the diff reaches the machine over ssh the same way the apply
            // does, so it resolves the same lookups
            val context =
                object :
                    ProvisionerApplyContext,
                    ProvisionerDiffContext {
                    override fun hasPendingChange(resource: BaseResource) = false

                    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(
                        lookup: ResourceLookupType,
                    ): RuntimeType? =
                        when (lookup) {
                            is SecretLookup<*> -> {
                                when (lookup.type) {
                                    SecretType.ServerSshPrivateKey ->
                                        SecretRuntime(SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshKey.privateKey))

                                    SecretType.ServerSshPublicKey ->
                                        SecretRuntime(SSHKeyUtils.ED25519.publicKeyToOpenSsh(sshKey.publicKey))

                                    SecretType.ServerSshHostPrivateKey ->
                                        SecretRuntime(SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshHostKey.privateKey))

                                    SecretType.ServerSshHostPublicKey ->
                                        SecretRuntime(SSHKeyUtils.ED25519.publicKeyToOpenSsh(sshHostKey.publicKey))

                                    else -> TODO("Not yet implemented")
                                }
                            }

                            is LibvirtVmLookup -> runBlocking { libvirtProvisioner.lookup(lookup, TestLookupContext) }

                            else -> TODO("Not yet implemented")
                        } as RuntimeType?
                }

            try {
                val appliedVm = libvirtProvisioner.apply(vm, context)
                appliedVm.shouldBeInstanceOf<Success<LibvirtVmRuntime>>()
                val ip = appliedVm.data.ipAddress.shouldNotBeNull()

                val resource =
                    AnsibleRoles(
                        vm.asLookup(),
                        vm.sshPrivateKey,
                        vm.sshHostPublicKey,
                        "deployment",
                    ) { listOf(PostgresStandaloneRole("test", "/data", "secret")) }

                // ansible-playbook has no plan mode, so the diff asks the machine what was applied
                // to it: a machine the roles never ran on carries no markers
                diffStatus(resource, context) shouldBe ResourceDiffStatus.missing

                val applied = provisioner.apply(resource, context)
                applied.shouldBeInstanceOf<Success<AnsibleRolesRuntime>>()
                applied.data.appliedRoles shouldBe listOf("blcks.cloud.postgres_standalone")

                val properties =
                    Properties().apply {
                        setProperty("user", "rds")
                        setProperty("password", "secret")
                        setProperty("sslmode", "disable")
                    }
                DriverManager.getConnection("jdbc:postgresql://$ip:5432/postgres", properties).use {
                    it.isValid(5) shouldBe true
                }

                // the markers the run left, read back off the machine
                diffStatus(resource, context) shouldBe ResourceDiffStatus.up_to_date

                // the same role told something else - a rotated password - is not what ran here
                val rotated =
                    AnsibleRoles(
                        vm.asLookup(),
                        vm.sshPrivateKey,
                        vm.sshHostPublicKey,
                        "deployment",
                    ) { listOf(PostgresStandaloneRole("test", "/data", "other-secret")) }
                diffStatus(rotated, context) shouldBe ResourceDiffStatus.has_changes
            } finally {
                libvirtProvisioner.destroy(LibvirtVmLookup(vm.name), TestDestroyContext)
            }
        }
    }

    private suspend fun diffStatus(
        resource: AnsibleRoles,
        context: ProvisionerDiffContext,
    ): ResourceDiffStatus {
        val diff = provisioner.diff(resource, context)
        diff.shouldBeInstanceOf<Success<ResourceDiff>>()
        return diff.data.status
    }
}
