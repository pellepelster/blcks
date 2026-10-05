package de.solidblocks.cloud.ansible

import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.roles.SshdRole
import de.solidblocks.cloud.ansible.roles.TcpForwarding
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleSshdTest {
    @Test
    fun `refuses passwords, so an account that gets one is still not a way in`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        effectiveConfig(vm) shouldContain "passwordauthentication no"
        effectiveConfig(vm) shouldContain "kbdinteractiveauthentication no"
        effectiveConfig(vm) shouldContain "permitemptypasswords no"
        effectiveConfig(vm) shouldContain "permitrootlogin without-password"
    }

    @Test
    fun `gives one connection three tries and thirty seconds`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        effectiveConfig(vm) shouldContain "maxauthtries 3"
        effectiveConfig(vm) shouldContain "logingracetime 30"
        effectiveConfig(vm) shouldContain "maxstartups 10:30:60"
    }

    @Test
    fun `lets nobody but the login account log in`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        effectiveConfig(vm) shouldContain "allowusers ${vm.user}"
    }

    @Test
    fun `permits the further accounts it was given beside the login account`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole(extraAllowUsers = listOf("operator")))

        effectiveConfig(vm) shouldContain "allowusers ${vm.user}"
        effectiveConfig(vm) shouldContain "allowusers operator"
    }

    @Test
    fun `takes the forwarding a machine has no use for away`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        effectiveConfig(vm) shouldContain "x11forwarding no"
        effectiveConfig(vm) shouldContain "allowagentforwarding no"
        effectiveConfig(vm) shouldContain "allowtcpforwarding no"
    }

    @Test
    fun `a machine with a tunnel keeps local forwarding only`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole(tcpForwarding = TcpForwarding.LOCAL))

        effectiveConfig(vm) shouldContain "allowtcpforwarding local"
    }

    @Test
    fun `rate-limits a source that keeps failing`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        effectiveConfig(vm) shouldContain "persourcepenalties "
    }

    @Test
    fun `the machine is still reachable after the role ran`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        ssh(vm, "systemctl is-active ssh.service") shouldBe "active"
        ssh(vm, "echo reachable") shouldBe "reachable"
    }

    @Test
    fun `applying the role again changes nothing`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())
        val writtenAt = ssh(vm, "sudo stat -c %Y /etc/ssh/sshd_config.d/50-blcks.conf")

        apply(vm, SshdRole())

        ssh(vm, "sudo stat -c %Y /etc/ssh/sshd_config.d/50-blcks.conf") shouldBe writtenAt
    }

    @Test
    fun `the drop-in is readable by root alone`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        ssh(vm, "sudo stat -c %a /etc/ssh/sshd_config.d/50-blcks.conf") shouldBe "600"
    }

    private fun effectiveConfig(vm: LibvirtWrapper.LibVirtVm) = ssh(vm, "sudo sshd -T")

    private fun apply(
        vm: LibvirtWrapper.LibVirtVm,
        role: SshdRole,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role),
        )
    }
}
