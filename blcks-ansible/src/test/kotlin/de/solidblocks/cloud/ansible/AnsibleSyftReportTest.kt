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

        ssh(vm, "sudo systemctl start apt-daily-upgrade.service")

        val cycloneDx = awaitReport(CYCLONEDX_PATH)
        val spdx = awaitReport(SPDX_PATH)

        cycloneDx.getHeader("Authorization") shouldBe "Server $token"
        spdx.getHeader("Authorization") shouldBe "Server $token"

        val bom = SbomParser.parse(cycloneDx.bodyAsString).shouldBeInstanceOf<Sbom.CycloneDx>()
        bom.bom.allComponents.size shouldBeGreaterThan 0
        bom.bom.allComponents.map { it.name } shouldContain "bash"

        val document = SbomParser.parse(spdx.bodyAsString).shouldBeInstanceOf<Sbom.Spdx>()
        document.document.packages.map { it.name } shouldContain "bash"

        val component = bom.bom.allComponents.first { it.name == "bash" }
        component.purl.shouldNotBeNull().value shouldStartWith "pkg:deb/debian/bash@"
        component.licenses.shouldNotBeEmpty()
        component.type shouldBe CycloneDxComponentType.LIBRARY

        bom.bom.allComponents.filter { component ->
            component.properties.any { it.name == "syft:package:type" && it.value == "linux-kernel-module" }
        } shouldBe emptyList()

        val spdxPackage = document.document.packages.first { it.name == "bash" }
        spdxPackage.purl.shouldNotBeNull().value shouldStartWith "pkg:deb/debian/bash@"

        listOf(bom.timestamp, document.timestamp).forEach {
            checkNotNull(it) { "the report says no time at all" } shouldBeAfter Instant.now().minus(REPORT_TIMEOUT)
        }
    }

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
