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
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
@Disabled
class AnsibleDockerQuadletTest {
    val wiremock = WireMockServer(options().dynamicPort())

    init {
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
        wiremock.start()
    }

    val notifyUrl = "http://localhost:${wiremock.port()}/ansible/events"

    // Quadlets need podman 4.4 and Debian 12 ships 4.3, so these need Debian 13 -
    // which currently does not boot under libvirt (it loops in GRUB), so every test
    // in this class fails on VM creation until that is resolved.
    private fun quadletVm(testbed: LibVirtVmTestbed) = testbed.createVM(image = "debian-13")

    private val whoami =
        DockerQuadletContainer(
            name = "whoami",
            image = "docker.io/traefik/whoami:v1.10.4",
            ports = listOf("8080:80"),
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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(DockerQuadletRole(listOf(whoami))),
            notifyUrl,
        )

        val response = get(vm.ip)

        response.statusCode() shouldBe 200
        // whoami echoes the request and the name it was given via the environment
        response.body() shouldContain "Hostname:"
        response.body() shouldContain "hello-from-quadlet"
    }

    @Test
    fun `keeps the container running across a reboot`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(DockerQuadletRole(listOf(whoami))),
            notifyUrl,
        )
        get(vm.ip).statusCode() shouldBe 200

        // The generated service only starts on boot through the quadlet's
        // WantedBy=, since a generated unit can never be systemctl enabled.
        val rebooted = testbed.reboot(vm)

        get(rebooted.ip).statusCode() shouldBe 200
    }

    @Test
    fun `re-applying the role changes nothing`(testbed: LibVirtVmTestbed) {
        val vm = quadletVm(testbed)
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile)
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
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile)

        Ansible().applyRoles(host, listOf(DockerQuadletRole(listOf(whoami))), notifyUrl)
        get(vm.ip).body() shouldContain "hello-from-quadlet"

        Ansible().applyRoles(
            host,
            listOf(DockerQuadletRole(listOf(whoami.copy(environment = mapOf("WHOAMI_NAME" to "changed"))))),
            notifyUrl,
        )

        get(vm.ip).body() shouldContain "changed"
    }
}
