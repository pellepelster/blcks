package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.ansible.events.AnsibleEventParser
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.roles.DockerQuadletContainer
import de.solidblocks.cloud.ansible.roles.DockerQuadletRole
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleDockerQuadletTest {
    val wiremock = WireMockServer(options().dynamicPort())

    init {
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
        wiremock.start()
    }

    val notifyUrl = "http://localhost:${wiremock.port()}/ansible/events"

    private fun quadletVm(testbed: LibVirtVmTestbed) = testbed.createVM(image = "debian-13")

    private val whoami =
        DockerQuadletContainer(
            name = "whoami",
            image = "docker.io/traefik/whoami:v1.10.4",
            ports = listOf("8080:8080"),
            command = "--port 8080",
            environment = mapOf("WHOAMI_NAME" to "hello-from-quadlet"),
        )

    private fun get(
        ip: String,
        path: String = "/",
    ): HttpResponse<String> =
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build()
            .send(
                HttpRequest.newBuilder(URI("http://$ip:8080$path")).timeout(Duration.ofSeconds(10)).build(),
                HttpResponse.BodyHandlers.ofString(),
            )

    @Test
    fun `deploys a container that answers over http`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(DockerQuadletRole(listOf(whoami))),
            notifyUrl,
        )

        val response = get(vm.ip)

        response.statusCode() shouldBe 200
        response.body() shouldContain "Hostname:"
        response.body() shouldContain "hello-from-quadlet"

        ssh(vm, "sudo stat -c '%a %U' /etc/containers/systemd/whoami.container") shouldBe "600 root"
    }

    @Test
    fun `runs the container unprivileged`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(DockerQuadletRole(listOf(whoami))),
            notifyUrl,
        )

        get(vm.ip).statusCode() shouldBe 200

        ssh(vm, "sudo podman inspect -f '{{.Config.User}}' whoami") shouldBe "10000:10000"
        ssh(vm, "sudo podman inspect -f '{{.EffectiveCaps}}' whoami") shouldBe "[]"
        ssh(vm, "sudo podman inspect -f '{{.HostConfig.SecurityOpt}}' whoami") shouldContain
            "no-new-privileges"
    }

    @Test
    fun `runs a container with the privileges it asks for`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)

        val privileged =
            whoami.copy(
                capabilities = listOf("NET_BIND_SERVICE"),
                readOnly = true,
            )

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(DockerQuadletRole(listOf(privileged))),
            notifyUrl,
        )

        get(vm.ip).statusCode() shouldBe 200

        ssh(vm, "sudo podman inspect -f '{{.EffectiveCaps}}' whoami") shouldContain
            "CAP_NET_BIND_SERVICE"
        ssh(vm, "sudo podman inspect -f '{{.HostConfig.ReadonlyRootfs}}' whoami") shouldBe "true"
    }

    @Test
    fun `keeps the container running across a reboot`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(DockerQuadletRole(listOf(whoami))),
            notifyUrl,
        )
        get(vm.ip).statusCode() shouldBe 200

        val rebooted = testbed.reboot(vm)

        awaitGet(rebooted.ip).statusCode() shouldBe 200
    }

    private fun awaitGet(ip: String): HttpResponse<String> {
        val deadline = Instant.now().plus(BOOT_TIMEOUT)

        while (Instant.now().isBefore(deadline)) {
            val response = runCatching { get(ip) }.getOrNull()

            if (response != null) {
                return response
            }

            Thread.sleep(BOOT_POLL_MILLIS)
        }

        return get(ip)
    }

    @Test
    fun `re-applying the role changes nothing`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey)
        val role = DockerQuadletRole(listOf(whoami))

        Ansible().applyRoles(host, listOf(role), notifyUrl)

        wiremock.resetRequests()
        Ansible().applyRoles(host, listOf(role), notifyUrl)

        val stats =
            wiremock
                .findAll(postRequestedFor(urlMatching(".*")))
                .map { AnsibleEventParser.parse(it.bodyAsString).event }
                .filterIsInstance<AnsibleEvent.Stats>()
                .single()

        val hostStats = stats.hosts[vm.ip].shouldNotBeNull()
        hostStats.failures shouldBe 0
        hostStats.changed shouldBe 0
    }

    @Test
    fun `redeploys the container when its definition changes`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey)

        Ansible().applyRoles(host, listOf(DockerQuadletRole(listOf(whoami))), notifyUrl)
        get(vm.ip).body() shouldContain "hello-from-quadlet"

        Ansible().applyRoles(
            host,
            listOf(DockerQuadletRole(listOf(whoami.copy(environment = mapOf("WHOAMI_NAME" to "changed"))))),
            notifyUrl,
        )

        get(vm.ip).body() shouldContain "changed"
    }

    companion object {
        private val BOOT_TIMEOUT: Duration = Duration.ofMinutes(2)

        private const val BOOT_POLL_MILLIS = 2000L
    }
}
