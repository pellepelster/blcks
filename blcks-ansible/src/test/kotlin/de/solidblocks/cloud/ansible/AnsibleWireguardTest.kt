package de.solidblocks.cloud.ansible

import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.roles.WireguardPeer
import de.solidblocks.cloud.ansible.roles.WireguardRole
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleWireguardTest {
    @Test
    fun `brings the interface up with the peers it was given`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, listOf(LAPTOP))

        ssh(vm, "sudo wg show blcks listen-port") shouldBe "51820"
        ssh(vm, "ip -4 -brief address show blcks") shouldContain "10.190.0.1/16"
        ssh(vm, "sudo wg show blcks peers") shouldBe LAPTOP.publicKey
        ssh(vm, "sudo stat -c %a /etc/wireguard/blcks.conf") shouldBe "600"
    }

    @Test
    fun `is enabled, so a machine that reboots comes back with its tunnel`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, listOf(LAPTOP))

        ssh(vm, "systemctl is-enabled wg-quick@blcks") shouldBe "enabled"
        ssh(vm, "systemctl is-active wg-quick@blcks") shouldBe "active"
    }

    @Test
    fun `adding a peer does not restart the interface`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, listOf(LAPTOP))
        val startedAt = activeSince(vm)

        apply(vm, listOf(LAPTOP, DESKTOP))

        ssh(vm, "sudo wg show blcks peers").lines().toSet() shouldBe setOf(LAPTOP.publicKey, DESKTOP.publicKey)
        activeSince(vm) shouldBe startedAt
    }

    @Test
    fun `removing a peer takes it off the running interface`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, listOf(LAPTOP, DESKTOP))
        val startedAt = activeSince(vm)

        apply(vm, listOf(LAPTOP))

        ssh(vm, "sudo wg show blcks peers") shouldBe LAPTOP.publicKey
        ssh(vm, "sudo cat /etc/wireguard/blcks.conf") shouldNotContain DESKTOP.publicKey
        activeSince(vm) shouldBe startedAt
    }

    @Test
    fun `a peer may send as itself and as nothing else`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, listOf(LAPTOP))

        ssh(vm, "sudo wg show blcks allowed-ips") shouldContain "10.190.0.2/32"
    }

    @Test
    fun `applying the same peers again changes nothing`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, listOf(LAPTOP))
        val startedAt = activeSince(vm)

        apply(vm, listOf(LAPTOP))

        activeSince(vm) shouldBe startedAt
        ssh(vm, "sudo wg show blcks peers") shouldBe LAPTOP.publicKey
    }

    @Test
    fun `a machine with no devices runs the interface with no peers`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, emptyList())

        ssh(vm, "systemctl is-active wg-quick@blcks") shouldBe "active"
        ssh(vm, "sudo wg show blcks peers") shouldBe ""
    }

    @Test
    fun `two machines are reached at the same address without colliding`(testbed: LibVirtVmTestbed) {
        val first = testbed.createVM()
        val second = testbed.createVM()

        apply(first, listOf(LAPTOP), privateKey = SERVER_PRIVATE_KEY)
        apply(second, listOf(LAPTOP), privateKey = OTHER_SERVER_PRIVATE_KEY)

        ssh(first, "ip -4 -brief address show blcks") shouldContain "10.190.0.1/16"
        ssh(second, "ip -4 -brief address show blcks") shouldContain "10.190.0.1/16"
        publicKey(first) shouldNotBe publicKey(second)
    }

    private fun activeSince(vm: LibvirtWrapper.LibVirtVm) =
        ssh(vm, "systemctl show --property=ActiveEnterTimestampMonotonic --value wg-quick@blcks")

    private fun publicKey(vm: LibvirtWrapper.LibVirtVm) = ssh(vm, "sudo wg show blcks public-key")

    private fun apply(
        vm: LibvirtWrapper.LibVirtVm,
        peers: List<WireguardPeer>,
        privateKey: String = SERVER_PRIVATE_KEY,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(WireguardRole(privateKey, "10.190.0.1/16", peers)),
        )
    }

    companion object {
        private const val SERVER_PRIVATE_KEY = "6KpcbTGP9EPvRTHtL5xNtj+8fKzp7Q3TnaZqvBpZg1Y="

        private const val OTHER_SERVER_PRIVATE_KEY = "cO3ZAKMr1UqLwlnLdRDbYaLnGYUFgHQqOSHiWvVeUmM="

        private val LAPTOP = WireguardPeer("device-one", "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=", "10.190.0.2")

        private val DESKTOP = WireguardPeer("device-two", "TrMvSoP4jYQlY6RIzBgbssQqY3vxI2Pi+y71lOWWXX0=", "10.190.0.3")
    }
}
