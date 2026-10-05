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

    private fun expected(roles: List<TypedRole>) = RoleMarkers.of(roles, ansible.roleContent)

    private class VmLookup(
        private val runtime: LibvirtVmRuntime?,
    ) : ResourceLookupProvider<LibvirtVmLookup, LibvirtVmRuntime> {
        override val supportedLookupType = LibvirtVmLookup::class

        override suspend fun lookup(
            lookup: LibvirtVmLookup,
            context: ProvisionerLookupContext,
        ) = runtime
    }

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

    private class PendingContext(
        lookupProviders: List<ResourceLookupProvider<*, *>>,
        attributes: List<Any>,
    ) : TestProvisionerContext(lookupProviders, attributes) {
        override fun hasPendingChange(resource: BaseResource) = true
    }

    private val unreachable = Markers(null)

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

    @Test
    fun `roles whose inputs changed since they were applied have changes`() {
        val ranWith = expected(listOf(CommonRole(), StorageRole(volumeDevice = "/dev/vdc")))

        diffFor(PreviousRun.SUCCEEDED, markers = Markers(ranWith)).status shouldBe ResourceDiffStatus.has_changes
    }

    @Test
    fun `a failed previous run means changes, whatever the machine carries`() {
        diffFor(PreviousRun.FAILED, markers = Markers(expected(applied))).status shouldBe ResourceDiffStatus.has_changes
        diffFor(PreviousRun.FAILED).status shouldBe ResourceDiffStatus.has_changes
    }

    @Test
    fun `an unreachable machine falls back to what the previous run said`() {
        diffFor(PreviousRun.NONE).status shouldBe ResourceDiffStatus.missing
        diffFor(PreviousRun.SUCCEEDED).status shouldBe ResourceDiffStatus.up_to_date
        diffFor(PreviousRun.UNKNOWN).status shouldBe ResourceDiffStatus.up_to_date
        diffFor().status shouldBe ResourceDiffStatus.up_to_date
    }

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

        markers.readHostPublicKey shouldBe Secrets.HOST_PUBLIC_KEY
    }

    @Test
    fun `a machine with a pending change has changes, whatever it carries`() {
        val markers = Markers(expected(applied))

        diffFor(PreviousRun.SUCCEEDED, machineHasPendingChange = true, markers = markers).status shouldBe
            ResourceDiffStatus.has_changes
        diffFor(PreviousRun.UNKNOWN, machineHasPendingChange = true, markers = markers).status shouldBe
            ResourceDiffStatus.has_changes
    }

    @Test
    fun `a missing machine has changes, whatever the previous run said`() {
        diffFor(PreviousRun.SUCCEEDED, machineExists = false).status shouldBe ResourceDiffStatus.has_changes
        diffFor(PreviousRun.UNKNOWN, machineExists = false).status shouldBe ResourceDiffStatus.has_changes
    }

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
            assembled shouldBe false
        }
    }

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
