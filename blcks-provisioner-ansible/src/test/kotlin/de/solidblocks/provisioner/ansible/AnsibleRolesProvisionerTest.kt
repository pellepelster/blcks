package de.solidblocks.provisioner.ansible

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProvisionerRunResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestLookupContext
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.lookup.SecretRuntime
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.provisioner.libvirt.LibvirtVmRuntime
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.UUID

class AnsibleRolesProvisionerTest {
    private val serverId = ServerId(UUID.randomUUID())

    private val ansible = Ansible()

    private val vm =
        LibvirtVm(
            "server1",
            SecretLookup(SecretType.ServerSshPrivateKey, serverId),
            SecretLookup(SecretType.ServerSshPublicKey, serverId),
            SecretLookup(SecretType.ServerSshHostPrivateKey, serverId),
            SecretLookup(SecretType.ServerSshHostPublicKey, serverId),
            cpu = 1,
            memory = 1,
            disk = 4,
        )

    private val applied = listOf(CommonRole(), StorageRole(volumeDevice = "/dev/vdb"))

    /** The markers a run of [roles] leaves, as the provisioner computes them to compare. */
    private fun expected(roles: List<TypedRole>) = RoleMarkers.of(roles, ansible.roleContent)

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

    /**
     * The secrets the diff opens the machine with, resolved like every other lookup: the key that
     * logs in, and the identity the machine has to answer with.
     */
    private object Secrets : ResourceLookupProvider<SecretLookup<*>, SecretRuntime> {
        const val PRIVATE_KEY = "the-private-key"

        const val HOST_PUBLIC_KEY = "ssh-ed25519 AAAA the-host-key"

        override val supportedLookupType = SecretLookup::class

        override suspend fun lookup(
            lookup: SecretLookup<*>,
            context: ProvisionerLookupContext,
        ) = when (lookup.type) {
            SecretType.ServerSshHostPublicKey -> SecretRuntime(HOST_PUBLIC_KEY)
            else -> SecretRuntime(PRIVATE_KEY)
        }
    }

    /** Stands in for the machine's answer, and records what it was asked for. */
    private class Markers(
        private val markers: Map<String, String>?,
        private val result: RoleMarkerReadResult? = null,
    ) : RoleMarkerReader {
        var readScope: String? = null

        var readHostPublicKey: String? = null

        override fun read(
            machine: ServerResourceRuntime,
            user: String,
            privateKey: String,
            hostPublicKey: String,
            scope: String,
        ): RoleMarkerReadResult {
            readScope = scope
            readHostPublicKey = hostPublicKey
            return result
                ?: markers?.let { RoleMarkerReadResult.Markers(it) }
                ?: RoleMarkerReadResult.Unreachable
        }
    }

    /** A context that answers a pending change for everything, the way a replaced parent reads. */
    private class PendingContext(
        lookupProviders: List<ResourceLookupProvider<*, *>>,
        attributes: List<Any>,
    ) : TestProvisionerContext(lookupProviders, attributes) {
        override fun hasPendingChange(resource: BaseResource) = true
    }

    /** A machine that cannot be asked - down, still booting, no address yet. */
    private val unreachable = Markers(null)

    /** A machine that answers on the address but is not the one the server was provisioned as. */
    private val foreignMachine = Markers(null, RoleMarkerReadResult.WrongHostIdentity("10.0.0.1"))

    private fun diffFor(
        previousRun: PreviousRun? = null,
        machineExists: Boolean = true,
        machineHasPendingChange: Boolean = false,
        markers: RoleMarkerReader = unreachable,
        run: AnsibleRun? = null,
        roles: List<TypedRole> = applied,
    ): ResourceDiff =
        runBlocking {
            val resource = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") { roles }
            val runtime =
                if (machineExists) LibvirtVmRuntime("server1", true, "10.0.0.1", 1, 1, 4) else null
            // the outcome of the previous run is a property of the run, so it arrives as a
            // context attribute rather than through the provisioner
            val providers = listOf(VmLookup(runtime), Secrets)
            val attributes = listOfNotNull(previousRun, run)
            val context =
                if (machineHasPendingChange) {
                    PendingContext(providers, attributes)
                } else {
                    TestProvisionerContext(providers, attributes)
                }
            val diff = AnsibleRolesProvisioner(ansible, markers).diff(resource, context)
            diff.shouldBeInstanceOf<Success<ResourceDiff>>()
            diff.data
        }

    @Test
    fun `a machine carrying the markers of the roles being applied is up to date`() {
        val diff = diffFor(PreviousRun.SUCCEEDED, markers = Markers(expected(applied)))

        diff.status shouldBe ResourceDiffStatus.up_to_date
        diff.changes.shouldBeEmpty()
        diff.needsRecreate() shouldBe false
    }

    /**
     * A machine deleted and created again comes up bare, however cleanly the roles ran on the one
     * before it, and the run that succeeded said so about a machine that is gone.
     */
    @Test
    fun `a machine carrying no markers has the roles missing, whatever the previous run said`() {
        diffFor(PreviousRun.SUCCEEDED, markers = Markers(emptyMap())).status shouldBe ResourceDiffStatus.missing
        diffFor(PreviousRun.UNKNOWN, markers = Markers(emptyMap())).status shouldBe ResourceDiffStatus.missing
    }

    @Test
    fun `a role the machine does not carry a marker for has changes`() {
        val partial = expected(listOf(CommonRole()))

        diffFor(PreviousRun.SUCCEEDED, markers = Markers(partial)).status shouldBe ResourceDiffStatus.has_changes
    }

    /** What a rotated password or a changed port comes to: the same roles, applied differently. */
    @Test
    fun `roles whose inputs changed since they were applied have changes`() {
        val ranWith = expected(listOf(CommonRole(), StorageRole(volumeDevice = "/dev/vdc")))

        diffFor(PreviousRun.SUCCEEDED, markers = Markers(ranWith)).status shouldBe ResourceDiffStatus.has_changes
    }

    /**
     * A failed run leaves the markers of the run before it, which can still match. The run decides
     * then, so a failed apply is retried rather than covered by a marker it did not write.
     */
    @Test
    fun `a failed previous run means changes, whatever the machine carries`() {
        diffFor(PreviousRun.FAILED, markers = Markers(expected(applied))).status shouldBe ResourceDiffStatus.has_changes
        diffFor(PreviousRun.FAILED).status shouldBe ResourceDiffStatus.has_changes
    }

    /** A machine that cannot be asked says nothing either way, and the recorded run decides. */
    @Test
    fun `an unreachable machine falls back to what the previous run said`() {
        diffFor(PreviousRun.NONE).status shouldBe ResourceDiffStatus.missing
        diffFor(PreviousRun.SUCCEEDED).status shouldBe ResourceDiffStatus.up_to_date
        diffFor(PreviousRun.UNKNOWN).status shouldBe ResourceDiffStatus.up_to_date
        // an absent attribute means the same, so a run without tracking keeps the old behaviour
        diffFor().status shouldBe ResourceDiffStatus.up_to_date
    }

    /**
     * A leftover machine already answers on the server's name. Every probe reaches it and none
     * authenticates it, and the run recorded against the machine it replaced succeeded, so falling
     * back to that run would report the roles up to date forever.
     */
    @Test
    fun `a machine that answers with another identity is an error, not the previous run`() {
        runBlocking {
            val resource = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") { applied }
            val context =
                TestProvisionerContext(
                    listOf(VmLookup(LibvirtVmRuntime("server1", true, "10.0.0.1", 1, 1, 4)), Secrets),
                    listOf(PreviousRun.SUCCEEDED),
                )

            val diff = AnsibleRolesProvisioner(ansible, foreignMachine).diff(resource, context)

            diff
                .shouldBeInstanceOf<Error<ResourceDiff>>()
                .error shouldContain "presents a host key that is not the one pinned for it"
        }
    }

    /**
     * Several deployments can apply roles to one machine, so the markers are read under the
     * deployment the run belongs to. A run without one names itself by its resource.
     */
    @Test
    fun `the markers are read under the deployment of the run`() {
        val markers = Markers(emptyMap())
        val run =
            AnsibleRun(
                "http://localhost/events",
                "token",
                DeploymentResourceId("deployment1"),
                ProvisionerRunResourceId("run1"),
            )

        diffFor(PreviousRun.SUCCEEDED, markers = markers, run = run)
        markers.readScope shouldBe "deployment1"

        diffFor(PreviousRun.SUCCEEDED, markers = markers)
        markers.readScope shouldBe "server1-machine-ansible-roles"
    }

    @Test
    fun `the markers are read over a session pinned to the machine's own identity`() {
        val markers = Markers(expected(applied))

        diffFor(PreviousRun.SUCCEEDED, markers = markers)

        // the host key, not the key that logs in: reading markers off the wrong machine would
        // report the roles of that one as applied to this one
        markers.readHostPublicKey shouldBe Secrets.HOST_PUBLIC_KEY
    }

    /**
     * A machine this run is about to replace is not the machine the roles were applied to, so
     * nothing it carries is about the machine that will come up.
     */
    @Test
    fun `a machine with a pending change has changes, whatever it carries`() {
        val markers = Markers(expected(applied))

        diffFor(PreviousRun.SUCCEEDED, machineHasPendingChange = true, markers = markers).status shouldBe
            ResourceDiffStatus.has_changes
        diffFor(PreviousRun.UNKNOWN, machineHasPendingChange = true, markers = markers).status shouldBe
            ResourceDiffStatus.has_changes
    }

    /** A machine that is not there took the roles with it, and there is nothing to read them off. */
    @Test
    fun `a missing machine has changes, whatever the previous run said`() {
        diffFor(PreviousRun.SUCCEEDED, machineExists = false).status shouldBe ResourceDiffStatus.has_changes
        diffFor(PreviousRun.UNKNOWN, machineExists = false).status shouldBe ResourceDiffStatus.has_changes
    }

    /** Roles that cannot be assembled cannot be compared either; the apply reports why. */
    @Test
    fun `roles that cannot be assembled have changes rather than reading as applied`() {
        runBlocking {
            val resource =
                AnsibleRoles(
                    vm.asLookup(),
                    vm.sshPrivateKey,
                    vm.sshHostPublicKey,
                    "machine",
                ) { throw RuntimeException("no storage volume to mount") }
            val context =
                TestProvisionerContext(
                    listOf(VmLookup(LibvirtVmRuntime("server1", true, "10.0.0.1", 1, 1, 4)), Secrets),
                    listOf(PreviousRun.SUCCEEDED),
                )

            val diff = AnsibleRolesProvisioner(ansible, Markers(emptyMap())).diff(resource, context)

            diff.shouldBeInstanceOf<Success<ResourceDiff>>().data.status shouldBe ResourceDiffStatus.has_changes
        }
    }

    @Test
    fun `roles that cannot be assembled fail the apply, naming the machine`() {
        runBlocking {
            // the block is resolved before anything else, so a role set that cannot be built
            // fails here rather than after five minutes of waiting for the machine's ssh
            val resource =
                AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") {
                    throw RuntimeException("no storage volume to mount")
                }

            val result = AnsibleRolesProvisioner(ansible, unreachable).apply(resource, TestProvisionerContext(emptyList()))

            result
                .shouldBeInstanceOf<Error<AnsibleRolesRuntime>>()
                .error shouldBe "assembling the roles for ${vm.asLookup().logText()} failed: no storage volume to mount"
        }
    }

    @Test
    fun `lookup returns null`() {
        runBlocking {
            AnsibleRolesProvisioner(ansible, unreachable)
                .lookup(AnsibleRolesLookup("server1-machine-ansible-roles"), TestLookupContext)
                .shouldBeNull()
        }
    }

    /** The lookup finds nothing, so a destroy over a group has to ask rather than skip. */
    @Test
    fun `is asked to destroy without a lookup`() {
        AnsibleRolesProvisioner(ansible, unreachable).destroysWithoutLookup shouldBe true
    }

    @Test
    fun `a lookup that carries no resource cannot be destroyed`() {
        runBlocking {
            val destroyed =
                AnsibleRolesProvisioner(ansible, unreachable)
                    .destroy(AnsibleRolesLookup("server1-machine-ansible-roles"), TestProvisionerContext(emptyList()))

            destroyed shouldBe false
        }
    }

    /** A machine that is gone took the roles with it: nothing is left to take off, and no run is needed. */
    @Test
    fun `destroying the roles of a machine that is gone is a removal that went through`() {
        runBlocking {
            var assembled = false
            val resource =
                AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") {
                    assembled = true
                    applied
                }
            val context = TestProvisionerContext(listOf(VmLookup(null), Secrets))

            val destroyed = AnsibleRolesProvisioner(ansible, unreachable).destroy(resource.asLookup(), context)

            destroyed shouldBe true
            // there is no machine to run against, so the roles are never even assembled
            assembled shouldBe false
        }
    }

    /**
     * The other case: the roles hold data their removal secures, a final backup say. A machine
     * that is gone ran no removal, so the data on its volume is unsecured and the destroy must
     * not report the roles as gone, or the deployment would be recorded as deleted and the volume
     * taken away with the next server destroy.
     */
    @Test
    fun `destroying roles that hold data on a machine that is gone is not a removal that went through`() {
        runBlocking {
            var assembled = false
            val resource =
                AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "deployment", holdsData = true) {
                    assembled = true
                    applied
                }
            val context = TestProvisionerContext(listOf(VmLookup(null), Secrets))

            val destroyed = AnsibleRolesProvisioner(ansible, unreachable).destroy(resource.asLookup(), context)

            destroyed shouldBe false
            // nothing to run against, so nothing is assembled; the decision is the resource's
            assembled shouldBe false
        }
    }

    @Test
    fun `roles that cannot be assembled fail the destroy`() {
        runBlocking {
            val resource =
                AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") {
                    throw RuntimeException("no storage volume to mount")
                }
            val context = TestProvisionerContext(listOf(VmLookup(LibvirtVmRuntime("server1", true, "10.0.0.1", 1, 1, 4)), Secrets))

            AnsibleRolesProvisioner(ansible, unreachable).destroy(resource.asLookup(), context) shouldBe false
        }
    }
}
