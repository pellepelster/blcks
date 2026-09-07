package de.solidblocks.cloud.ansible

import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * What a machine says about the roles applied to it - the markers a later diff reads back instead
 * of trusting a record kept beside the machine (see the `role_markers` role and [RoleMarkers]).
 *
 * Every assertion here reads the markers the way the diff does: over ssh, as the login account,
 * without sudo. A marker the diff cannot read is a marker that does not exist.
 */
@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleRoleMarkersTest {
    private val storage = StorageRole(LibvirtWrapper.DATA_DISK_DEVICE)

    private fun apply(
        vm: LibvirtWrapper.LibVirtVm,
        roles: List<TypedRole>,
        scope: String? = "deployment1",
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            roles,
            markerScope = scope,
        )
    }

    /** The markers of [scope], read with the command the diff runs. */
    private fun markers(
        vm: LibvirtWrapper.LibVirtVm,
        scope: String = "deployment1",
    ) = RoleMarkers.parse(ssh(vm, RoleMarkers.readCommand(scope)))

    @Test
    fun `a run writes a marker per role it applied, under its scope`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        val applied = listOf(CommonRole(), storage)

        apply(vm, applied)

        // the fingerprints the roles would leave, as the diff computes them before comparing
        markers(vm) shouldBe RoleMarkers.of(applied)
        markers(vm).keys shouldBe setOf("blcks.cloud.common", "blcks.cloud.storage")
        ssh(vm, "ls /var/lib/blcks/roles/deployment1") shouldContain "blcks.cloud.storage"
    }

    /** Read as the login account and without sudo, which is all the diff has. */
    @Test
    fun `the markers are readable by whoever logs in`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)

        apply(vm, listOf(storage))

        ssh(vm, "stat -c '%U %a' /var/lib/blcks/roles/deployment1/blcks.cloud.storage") shouldBe "root 644"
        ssh(vm, "cat /var/lib/blcks/roles/deployment1/blcks.cloud.storage") shouldBe
            RoleMarkers.of(listOf(storage)).values.single()
    }

    /** What a rotated password or a changed port comes to: the same role, applied differently. */
    @Test
    fun `a role applied with other inputs leaves another marker`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        apply(vm, listOf(storage))
        val before = markers(vm)

        val elsewhere = StorageRole(LibvirtWrapper.DATA_DISK_DEVICE, localSnapshot = false)
        apply(vm, listOf(elsewhere))

        markers(vm) shouldBe RoleMarkers.of(listOf(elsewhere))
        markers(vm) shouldNotBe before
    }

    /**
     * A marker left behind would go on saying its role is applied, and the diff would keep
     * comparing against a role this deployment no longer has.
     */
    @Test
    fun `a role that is no longer applied loses its marker`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        apply(vm, listOf(CommonRole(), storage))

        apply(vm, listOf(storage))

        markers(vm) shouldBe RoleMarkers.of(listOf(storage))
        ssh(vm, "test -e /var/lib/blcks/roles/deployment1/blcks.cloud.common && echo yes || echo no") shouldBe "no"
    }

    /**
     * Several deployments can apply roles to one machine, and each has to be able to read back
     * what it applied rather than what the other one did.
     */
    @Test
    fun `two scopes on one machine keep their own markers`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        val elsewhere = StorageRole(LibvirtWrapper.DATA_DISK_DEVICE, localSnapshot = false)

        apply(vm, listOf(storage), scope = "deployment1")
        apply(vm, listOf(elsewhere), scope = "deployment2")

        markers(vm, "deployment1") shouldBe RoleMarkers.of(listOf(storage))
        markers(vm, "deployment2") shouldBe RoleMarkers.of(listOf(elsewhere))
    }

    /** A run with nobody to answer to applies the roles and records nothing. */
    @Test
    fun `a run without a scope leaves no markers`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)

        apply(vm, listOf(storage), scope = null)

        ssh(vm, "test -e /var/lib/blcks/roles && echo yes || echo no") shouldBe "no"
        markers(vm) shouldBe emptyMap()
    }

    /**
     * The case the markers exist for: a machine that was deleted and created again carries none of
     * them, however cleanly the roles ran on the machine before it - so the diff sees the roles
     * missing rather than a record saying they went through.
     */
    @Test
    fun `a machine created again carries no markers`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        apply(vm, listOf(storage))
        markers(vm) shouldBe RoleMarkers.of(listOf(storage))

        val recreated = testbed.recreate(vm)

        markers(recreated) shouldBe emptyMap()
    }

    /** A machine the roles never ran on answers nothing, rather than failing to answer. */
    @Test
    fun `a machine no run ever touched answers with no markers`(vm: LibvirtWrapper.LibVirtVm) {
        markers(vm) shouldBe emptyMap()
    }

    /**
     * A run that took the roles off the machine takes their markers too, so the next diff reads
     * them as missing rather than as applied - and only this scope's: another deployment's
     * markers on the same machine are its own.
     */
    @Test
    fun `removing the roles takes the scope's markers with them`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        apply(vm, listOf(storage), scope = "deployment1")
        apply(vm, listOf(storage), scope = "deployment2")

        Ansible().removeRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(storage),
            markerScope = "deployment1",
        )

        markers(vm, "deployment1") shouldBe emptyMap()
        ssh(vm, "test -e /var/lib/blcks/roles/deployment1 && echo yes || echo no") shouldBe "no"
        markers(vm, "deployment2") shouldBe RoleMarkers.of(listOf(storage))
        // the storage role has no removal: the volume is the machine's, and stays mounted
        ssh(vm, "findmnt -n -o TARGET /storage/volume || echo unmounted") shouldBe "/storage/volume"
    }
}
