package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import com.github.tomakehurst.wiremock.verification.LoggedRequest
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.SbomReportConfig
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.syft.Sbom
import de.solidblocks.syft.SbomParser
import de.solidblocks.syft.cyclonedx.CycloneDxComponentType
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration
import java.time.Instant

/**
 * What a machine reports of the packages it has: one SBOM in each format, posted with the api secret
 * of its server. The report is made on the machine, so wiremock is reached over the libvirt bridge
 * rather than the loopback the ansible callback uses.
 */
@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleSyftReportTest {
    private val wiremock = WireMockServer(options().dynamicPort())

    private val token = "server-api-secret"

    @BeforeEach
    fun startReportEndpoints() {
        wiremock.start()
        wiremock.stubFor(post(urlEqualTo(CYCLONEDX_PATH)).willReturn(aResponse().withStatus(204)))
        wiremock.stubFor(post(urlEqualTo(SPDX_PATH)).willReturn(aResponse().withStatus(204)))
    }

    @AfterEach
    fun stopReportEndpoints() {
        wiremock.stop()
    }

    @Test
    fun `a machine reports both sboms, with the api secret of its server`(vm: LibvirtWrapper.LibVirtVm) {
        // localhost inside the domain is the domain itself, so the endpoint is named by the
        // address the host answers on for the network the domain is attached to
        val endpoint = "http://${vm.ip.substringBeforeLast('.')}.1:${wiremock.port()}"

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(
                CommonRole(
                    sbomReport =
                        SbomReportConfig(
                            cycloneDxUrl = "$endpoint$CYCLONEDX_PATH",
                            spdxUrl = "$endpoint$SPDX_PATH",
                            apiToken = token,
                        ),
                ),
            ),
        )

        // the report follows the upgrade, so the upgrade is what starts it
        ssh(vm, "sudo systemctl start apt-daily-upgrade.service")

        val cycloneDx = awaitReport(CYCLONEDX_PATH)
        val spdx = awaitReport(SPDX_PATH)

        // both carry the secret of the server, under the scheme the controller reads
        cycloneDx.getHeader("Authorization") shouldBe "Server $token"
        spdx.getHeader("Authorization") shouldBe "Server $token"

        // and both are the document they say they are, holding the packages of the machine
        val bom = SbomParser.parse(cycloneDx.bodyAsString).shouldBeInstanceOf<Sbom.CycloneDx>()
        bom.bom.allComponents.size shouldBeGreaterThan 0
        bom.bom.allComponents.map { it.name } shouldContain "bash"

        val document = SbomParser.parse(spdx.bodyAsString).shouldBeInstanceOf<Sbom.Spdx>()
        document.document.packages.map { it.name } shouldContain "bash"

        // The scan reads the whole machine, not the package database alone: the package URL names
        // the distribution from /etc/os-release and the license comes from /usr/share/doc. Neither
        // is below /var/lib/dpkg, and a scan of that alone reported both empty.
        val component = bom.bom.allComponents.first { it.name == "bash" }
        component.purl.shouldNotBeNull().value shouldStartWith "pkg:deb/debian/bash@"
        component.licenses.shouldNotBeEmpty()
        // and CycloneDX says what kind of thing it is, which is the format the package list reads
        component.type shouldBe CycloneDxComponentType.LIBRARY

        // kernel modules are not cataloged: most have no version, and syft stubs it as UNKNOWN
        bom.bom.allComponents.filter { component ->
            component.properties.any { it.name == "syft:package:type" && it.value == "linux-kernel-module" }
        } shouldBe emptyList()

        val spdxPackage = document.document.packages.first { it.name == "bash" }
        spdxPackage.purl.shouldNotBeNull().value shouldStartWith "pkg:deb/debian/bash@"

        // each says when it was scanned, which is what dates the report on the controller
        listOf(bom.timestamp, document.timestamp).forEach {
            checkNotNull(it) { "the report says no time at all" } shouldBeAfter Instant.now().minus(REPORT_TIMEOUT)
        }
    }

    /** The report runs after the upgrade returns, so the request arrives some time later. */
    private fun awaitReport(path: String): LoggedRequest {
        val deadline = Instant.now().plus(REPORT_TIMEOUT)
        while (Instant.now() < deadline) {
            val requests = wiremock.findAll(postRequestedFor(urlEqualTo(path)))
            if (requests.isNotEmpty()) {
                return requests.single()
            }
            Thread.sleep(POLL_MILLIS)
        }
        throw AssertionError("no report posted to $path within $REPORT_TIMEOUT")
    }

    private infix fun Instant.shouldBeAfter(other: Instant) = (this > other) shouldBe true

    companion object {
        private const val CYCLONEDX_PATH = "/api/v1/syft/reports/cyclonedx"

        private const val SPDX_PATH = "/api/v1/syft/reports/spdx"

        private val REPORT_TIMEOUT: Duration = Duration.ofMinutes(5)

        private const val POLL_MILLIS = 2000L
    }
}
