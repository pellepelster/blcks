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

/**
 * Read back with `sshd -T`, which prints what the daemon actually resolved from every file it
 * includes. Asserting the drop-in's own text would only say the file was written, not that sshd
 * kept the value over the one of the vendor.
 */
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
        // sshd -T answers with the legacy spelling of prohibit-password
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

    /**
     * The account the run connects as is permitted without the caller naming it. A machine whose
     * login account is not root - a libvirt one is `debian` - would otherwise be locked out by the
     * very run that hardens it.
     */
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

        // sshd -T prints one line per permitted account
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

    /** What the controller and the logs server need: `ssh -L` in, `ssh -R` still refused. */
    @Test
    fun `a machine with a tunnel keeps local forwarding only`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole(tcpForwarding = TcpForwarding.LOCAL))

        effectiveConfig(vm) shouldContain "allowtcpforwarding local"
    }

    /** What a machine a service runs on needs, whose service the controller reaches over ssh. */
    @Test
    fun `a machine the controller reaches a service on permits forwarding`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole(tcpForwarding = TcpForwarding.ALL))

        effectiveConfig(vm) shouldContain "allowtcpforwarding yes"
    }

    /** The role's answer to the guessing attempts, in place of a fail2ban that needs a firewall. */
    @Test
    fun `rate-limits a source that keeps failing`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        // debian-13 carries an sshd new enough for the keyword; an older one would leave it out
        // rather than write a configuration the daemon refuses.
        effectiveConfig(vm) shouldContain "persourcepenalties "
    }

    /**
     * The run is made over ssh, so a daemon that will not come back takes the machine with it. The
     * drop-in is validated before it lands and the daemon is reloaded rather than restarted.
     */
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

    /** Nothing but root reads it, as with every other file that says who may reach the machine. */
    @Test
    fun `the drop-in is readable by root alone`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, SshdRole())

        ssh(vm, "sudo stat -c %a /etc/ssh/sshd_config.d/50-blcks.conf") shouldBe "600"
    }

    /** What sshd resolved from every file it reads, lowercased keywords and all. */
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
