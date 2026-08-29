package de.solidblocks.provisioner.ansible

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestLookupContext
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.provisioner.libvirt.LibvirtVmRuntime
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

    /**
     * Stands in for the machine's own provider: a runtime when the machine is there, null when it
     * is not, which is what a deleted or replaced one looks up as.
     */
    private class VmLookup(
        private val runtime: LibvirtVmRuntime?,
    ) : ResourceLookupProvider<LibvirtVmLookup, LibvirtVmRuntime> {
        override val supportedLookupType = LibvirtVmLookup::class

        override suspend fun lookup(
            lookup: LibvirtVmLookup,
            context: ProvisionerLookupContext,
        ) = runtime
    }

    /** A context that answers a pending change for everything, the way a replaced parent reads. */
    private class PendingContext(
        lookupProviders: List<ResourceLookupProvider<*, *>>,
        attributes: List<Any>,
    ) : TestProvisionerContext(lookupProviders, attributes) {
        override fun hasPendingChange(resource: BaseResource) = true
    }

    private fun diffFor(
        previousRun: PreviousRun? = null,
        machineExists: Boolean = true,
        machineHasPendingChange: Boolean = false,
    ): ResourceDiff =
        runBlocking {
            val resource = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey) { listOf(CommonRole()) }
            val runtime =
                if (machineExists) LibvirtVmRuntime("server1", true, "10.0.0.1", 1, 1, 4) else null
            // the outcome of the previous run is a property of the run, so it arrives as a
            // context attribute rather than through the provisioner
            val providers = listOf(VmLookup(runtime))
            val context =
                if (machineHasPendingChange) {
                    PendingContext(providers, listOfNotNull(previousRun))
                } else {
                    TestProvisionerContext(providers, attributes = listOfNotNull(previousRun))
                }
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
        diffFor().status shouldBe ResourceDiffStatus.up_to_date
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

    /**
     * A machine this run is about to replace is not the machine the roles were applied to, so what
     * the previous run said about them is about a machine that is on its way out.
     */
    @Test
    fun `a machine with a pending change has changes, whatever the previous run said`() {
        diffFor(PreviousRun.SUCCEEDED, machineHasPendingChange = true).status shouldBe ResourceDiffStatus.has_changes
        diffFor(PreviousRun.UNKNOWN, machineHasPendingChange = true).status shouldBe ResourceDiffStatus.has_changes
    }

    /**
     * A machine that was deleted and created again comes up bare, however cleanly the roles were
     * applied to the one before it - so the run that succeeded says nothing about this machine.
     */
    @Test
    fun `a missing machine has changes, whatever the previous run said`() {
        diffFor(PreviousRun.SUCCEEDED, machineExists = false).status shouldBe ResourceDiffStatus.has_changes
        diffFor(PreviousRun.UNKNOWN, machineExists = false).status shouldBe ResourceDiffStatus.has_changes
    }
}
