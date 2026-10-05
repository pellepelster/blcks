package de.solidblocks.cloud.ansible

import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.roles.DockerQuadletContainer
import de.solidblocks.cloud.ansible.roles.DockerQuadletRole
import de.solidblocks.cloud.ansible.roles.NftablesAllowance
import de.solidblocks.cloud.ansible.roles.NftablesRole
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.utils.runProcess
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.io.path.absolutePathString

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleNftablesTest {
    private val closedPort = 9999

    @Test
    fun `refuses a port it was not told to keep`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()
        listenOn(vm, closedPort)
        reachable(vm.ip, closedPort) shouldBe true

        apply(vm, NftablesRole())

        reachable(vm.ip, closedPort) shouldBe false
        ssh(vm, "curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:$closedPort/") shouldBe "200"
    }

    @Test
    fun `answers on a port it was told to keep`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()
        listenOn(vm, closedPort)

        apply(vm, NftablesRole(publicTcpPorts = listOf(22, closedPort)))

        reachable(vm.ip, closedPort) shouldBe true
    }

    @Test
    fun `keeps a port for the source that was named, and for nobody else`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()
        listenOn(vm, closedPort)

        apply(
            vm,
            NftablesRole(
                allowFrom = listOf(NftablesAllowance(source = "10.90.0.0/24", tcp = listOf(closedPort))),
            ),
        )

        effectiveRules(vm) shouldContain "ip saddr 10.90.0.0/24 tcp dport 9999 accept"
        reachable(vm.ip, closedPort) shouldBe false
    }

    @Test
    fun `the machine is still reachable after the role ran`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, NftablesRole())

        ssh(vm, "echo reachable") shouldBe "reachable"
        effectiveRules(vm) shouldContain "policy drop"
    }

    @Test
    fun `the rules are back after a reboot`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()
        apply(vm, NftablesRole())

        val rebooted = testbed.reboot(vm)

        ssh(rebooted, "sudo nft list table inet blcks") shouldContain "policy drop"
        ssh(rebooted, "systemctl is-active blcks-nftables.service") shouldBe "active"
    }

    @Test
    fun `applying the role again changes nothing`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, NftablesRole())
        val writtenAt = ssh(vm, "sudo stat -c %Y /etc/blcks/nftables.nft")

        apply(vm, NftablesRole())

        ssh(vm, "sudo stat -c %Y /etc/blcks/nftables.nft") shouldBe writtenAt
    }

    @Test
    fun `the ruleset is readable by root alone`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()

        apply(vm, NftablesRole())

        ssh(vm, "sudo stat -c %a /etc/blcks/nftables.nft") shouldBe "600"
    }

    @Test
    fun `leaves podman its network`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM()
        applyQuadlet(vm)
        ssh(vm, "sudo podman network create --subnet $containerSubnet $containerNetwork")
        ssh(vm, "sudo podman run -d --name resolver --network $containerNetwork $alpine sleep 600")

        apply(vm, NftablesRole())
        resolves(vm) shouldNotBe 0

        apply(vm, NftablesRole(containerNetworks = listOf(containerSubnet)))

        resolves(vm) shouldBe 0
        ssh(vm, "sudo nft list tables") shouldContain "table inet netavark"
        get(vm.ip).statusCode() shouldBe 200
    }

    private val containerNetwork = "blcks-test"
    private val containerSubnet = "10.90.0.0/24"
    private val alpine = "docker.io/library/alpine:3.21"

    private val whoami =
        DockerQuadletContainer(
            name = "whoami",
            image = "docker.io/traefik/whoami:v1.10.4",
            ports = listOf("8080:8080"),
            command = "--port 8080",
        )

    private fun effectiveRules(vm: LibvirtWrapper.LibVirtVm) = ssh(vm, "sudo nft list table inet blcks")

    private fun resolves(vm: LibvirtWrapper.LibVirtVm) =
        status(vm, "sudo podman run --rm --network $containerNetwork $alpine nslookup resolver")

    private fun listenOn(
        vm: LibvirtWrapper.LibVirtVm,
        port: Int,
    ) {
        ssh(
            vm,
            "sudo sh -c 'setsid python3 -m http.server $port --bind 0.0.0.0 " +
                ">/dev/null 2>&1 </dev/null &'",
        )
        ssh(vm, "for i in \$(seq 30); do ss -tln | grep -q ':$port ' && exit 0; sleep 1; done; exit 1")
    }

    private fun reachable(
        ip: String,
        port: Int,
    ): Boolean =
        try {
            Socket().use {
                it.connect(InetSocketAddress(ip, port), Duration.ofSeconds(5).toMillis().toInt())
                true
            }
        } catch (e: IOException) {
            false
        }

    private fun get(ip: String): HttpResponse<String> =
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build()
            .send(
                HttpRequest.newBuilder(URI("http://$ip:8080/")).timeout(Duration.ofSeconds(10)).build(),
                HttpResponse.BodyHandlers.ofString(),
            )

    private fun status(
        vm: LibvirtWrapper.LibVirtVm,
        command: String,
    ) = runProcess(
        listOf(
            "ssh",
            "-i",
            vm.sshPrivateKeyFile.absolutePathString(),
            "-o",
            "BatchMode=yes",
            "-o",
            "IdentitiesOnly=yes",
            "-o",
            "StrictHostKeyChecking=no",
            "-o",
            "UserKnownHostsFile=/dev/null",
            "${vm.user}@${vm.ip}",
            command,
        ),
    ).exitCode

    private fun applyQuadlet(vm: LibvirtWrapper.LibVirtVm) =
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(DockerQuadletRole(listOf(whoami))),
        )

    private fun apply(
        vm: LibvirtWrapper.LibVirtVm,
        role: NftablesRole,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role),
        )
    }
}
