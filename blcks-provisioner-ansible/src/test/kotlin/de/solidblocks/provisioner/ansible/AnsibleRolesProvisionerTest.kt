package de.solidblocks.provisioner.ansible

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestDiffContext
import de.solidblocks.cloud.api.TestLookupContext
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.libvirt.LibvirtVm
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.UUID

class AnsibleRolesProvisionerTest {
    private val provisioner = AnsibleRolesProvisioner(Ansible())

    private val serverId = ServerId(UUID.randomUUID())

    private val vm =
        LibvirtVm(
            "server1",
            SecretLookup(SecretType.ServerSshPrivateKey, serverId),
            SecretLookup(SecretType.ServerSshPublicKey, serverId),
            cpu = 1,
            memory = 1,
            disk = 4,
        )

    private fun diffFor(previousRun: PreviousRun): ResourceDiff =
        runBlocking {
            val resource = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey) { listOf(CommonRole()) }
            // the outcome of the previous run is a property of the run, so it arrives as a
            // context attribute rather than through the provisioner
            val context = TestProvisionerContext(emptyList(), attributes = listOf(previousRun))
            val diff = provisioner.diff(resource, context)
            diff.shouldBeInstanceOf<Success<ResourceDiff>>()
            diff.data
        }

    @Test
    fun `roles that never ran are missing`() {
        diffFor(PreviousRun.NONE).status shouldBe ResourceDiffStatus.missing
    }

    @Test
    fun `a failed previous run means changes, so the apply is retried`() {
        diffFor(PreviousRun.FAILED).status shouldBe ResourceDiffStatus.has_changes
    }

    @Test
    fun `a clean previous run is up to date`() {
        val diff = diffFor(PreviousRun.SUCCEEDED)
        diff.status shouldBe ResourceDiffStatus.up_to_date
        diff.changes.shouldBeEmpty()
        diff.needsRecreate() shouldBe false
    }

    @Test
    fun `without run tracking the roles stay up to date, as before`() {
        diffFor(PreviousRun.UNKNOWN).status shouldBe ResourceDiffStatus.up_to_date
        // an absent attribute means the same, so a run without tracking keeps the old behaviour
        runBlocking {
            val resource = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey) { listOf(CommonRole()) }
            val diff = provisioner.diff(resource, TestDiffContext)
            diff.shouldBeInstanceOf<Success<ResourceDiff>>()
            diff.data.status shouldBe ResourceDiffStatus.up_to_date
        }
    }

    @Test
    fun `roles that cannot be assembled fail the apply, naming the machine`() {
        runBlocking {
            // the block is resolved before anything else, so a role set that cannot be built
            // fails here rather than after five minutes of waiting for the machine's ssh
            val resource =
                AnsibleRoles(vm.asLookup(), vm.sshPrivateKey) {
                    throw RuntimeException("no storage volume to mount")
                }

            val result = provisioner.apply(resource, TestProvisionerContext(emptyList()))

            result
                .shouldBeInstanceOf<Error<AnsibleRolesRuntime>>()
                .error shouldBe "assembling the roles for ${vm.asLookup().logText()} failed: no storage volume to mount"
        }
    }

    @Test
    fun `lookup returns null`() {
        runBlocking {
            provisioner.lookup(AnsibleRolesLookup("server1-ansible-roles"), TestLookupContext).shouldBeNull()
        }
    }
}
