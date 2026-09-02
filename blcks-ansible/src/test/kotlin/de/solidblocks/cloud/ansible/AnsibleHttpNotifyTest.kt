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
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleHttpNotifyTest {
    private val wiremock = WireMockServer(options().dynamicPort())

    /** Only known once the server picked its port, so read per use rather than at construction. */
    private val notifyUrl get() = "http://localhost:${wiremock.port()}/ansible/events"

    @BeforeEach
    fun startNotifyEndpoint() {
        wiremock.start()
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
    }

    // Started per test and stopped again: the server holds a port and a jetty thread pool, and
    // one left running outlives the test for the rest of the jvm.
    @AfterEach
    fun stopNotifyEndpoint() {
        wiremock.stop()
    }

    @Test
    fun `receives ansible events`(vm: LibvirtWrapper.LibVirtVm) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(CommonRole()),
            httpNotifyUrl = notifyUrl,
            httpNotifyToken = "test-token",
            eventMetadata = mapOf("test-key" to "test-value"),
        )

        val requests = wiremock.findAll(postRequestedFor(urlMatching(".*")))
        requests.forEach { it.getHeader("Authorization") shouldBe "Ansible test-token" }

        val envelopes = requests.map { AnsibleEventParser.parse(it.bodyAsString) }
        envelopes.forEach { it.meta shouldBe mapOf("test-key" to "test-value") }

        val events = envelopes.map { it.event }

        events.filterIsInstance<AnsibleEvent.PlayStart>().shouldNotBeEmpty()
        events.filterIsInstance<AnsibleEvent.TaskStart>().shouldNotBeEmpty()
        events.filterIsInstance<AnsibleEvent.Ok>().map { it.host } shouldContain vm.ip

        val stats = events.filterIsInstance<AnsibleEvent.Stats>()
        stats.size shouldBe 1
        val hostStats = stats.single().hosts[vm.ip].shouldNotBeNull()
        hostStats.failures shouldBe 0
        hostStats.unreachable shouldBe 0
        hostStats.ok shouldBeGreaterThan 0
    }
}
