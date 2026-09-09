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

    // Quadlets need podman 4.4 and Debian 12 ships 4.3, so these need Debian 13.
    private fun quadletVm(testbed: LibVirtVmTestbed) = testbed.createVM(image = "debian-13")

    // Listens on 8080 rather than its default 80: the role runs containers as an
    // unprivileged account, and whether a privileged port can be bound without
    // NET_BIND_SERVICE is then a property of the container runtime's default
    // sysctls, which is not what these tests are about.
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
        // whoami echoes the request and the name it was given via the environment
        response.body() shouldContain "Hostname:"
        response.body() shouldContain "hello-from-quadlet"

        // the unit carries the environment, secrets included, so only root may read it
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

        // it still answers, so the defaults did not cost it anything it needed
        get(vm.ip).statusCode() shouldBe 200

        ssh(vm, "sudo podman inspect -f '{{.Config.User}}' whoami") shouldBe "10000:10000"
        // the effective set is what a compromised process could act with
        ssh(vm, "sudo podman inspect -f '{{.EffectiveCaps}}' whoami") shouldBe "[]"
        ssh(vm, "sudo podman inspect -f '{{.HostConfig.SecurityOpt}}' whoami") shouldContain
            "no-new-privileges"
    }

    @Test
    fun `runs a container with the privileges it asks for`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)

        // NET_BIND_SERVICE is what a container binding a privileged port needs; a
        // read-only container is the other half of what the deployed stack asks for.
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

        // The generated service only starts on boot through the quadlet's
        // WantedBy=, since a generated unit can never be systemctl enabled.
        val rebooted = testbed.reboot(vm)

        awaitGet(rebooted.ip).statusCode() shouldBe 200
    }

    /**
     * [get], polled until the machine answers.
     *
     * `reboot` comes back when the machine takes an ssh connection again, which is before podman
     * has started the container systemd generated the unit for. A single request there is a race
     * with the boot rather than a test of what the role did.
     */
    private fun awaitGet(ip: String): HttpResponse<String> {
        val deadline = Instant.now().plus(BOOT_TIMEOUT)

        while (Instant.now().isBefore(deadline)) {
            val response = runCatching { get(ip) }.getOrNull()

            if (response != null) {
                return response
            }

            Thread.sleep(BOOT_POLL_MILLIS)
        }

        // uncaught, so a machine that never answers fails with the reason rather than a timeout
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
        /** How long a machine has to answer after a boot; podman starts the container in it. */
        private val BOOT_TIMEOUT: Duration = Duration.ofMinutes(2)

        private const val BOOT_POLL_MILLIS = 2000L
    }
}
