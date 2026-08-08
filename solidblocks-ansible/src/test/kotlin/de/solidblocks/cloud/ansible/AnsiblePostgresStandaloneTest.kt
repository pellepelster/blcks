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
import de.solidblocks.cloud.ansible.kotest.acceptSuperuserLogin
import de.solidblocks.cloud.ansible.kotest.containDog
import de.solidblocks.cloud.ansible.kotest.createDogsTable
import de.solidblocks.cloud.ansible.kotest.insertDog
import de.solidblocks.cloud.ansible.kotest.isListeningOn
import de.solidblocks.cloud.ansible.kotest.postgresConnection
import de.solidblocks.cloud.ansible.kotest.shouldHaveServerMajorVersion
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.pki.CaUtils
import de.solidblocks.pki.CertificateWithKey
import de.solidblocks.provider.libvirt.LibvirtWrapper
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNot
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.io.StringReader
import java.nio.file.Path
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsiblePostgresStandaloneTest {
    val wiremock = WireMockServer(options().dynamicPort())

    init {
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
        wiremock.start()
    }

    val notifyUrl = "http://localhost:${wiremock.port()}/ansible/events"

    @Test
    fun `installs two postgres instances of different versions side by side`(vm: LibvirtWrapper.LibVirtVm) {
        val roles =
            listOf(
                PostgresStandaloneRole(
                    "alpha",
                    "/data/a",
                    "alpha-secret",
                ),
                PostgresStandaloneRole(
                    "beta",
                    "/data/b",
                    "beta-secret",
                    port = 5433,
                    version = 17,
                ),
            )

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            roles,
            notifyUrl,
        )

        vm.ip isListeningOn 5432
        vm.ip isListeningOn 5433

        vm.ip should acceptSuperuserLogin(5432, "alpha-secret")
        vm.ip should acceptSuperuserLogin(5433, "beta-secret")

        vm.ip.postgresConnection(5432, "rds", "alpha-secret").shouldHaveServerMajorVersion(18)
        vm.ip.postgresConnection(5433, "rds", "beta-secret").shouldHaveServerMajorVersion(17)
    }

    @Test
    fun `rotates superuser password`(vm: LibvirtWrapper.LibVirtVm) {
        val role = PostgresStandaloneRole(generateTestId(), "/data", "first-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(role),
            notifyUrl,
        )
        vm.ip should acceptSuperuserLogin(5432, "first-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(role.copy(password = "second-secret")),
            httpNotifyUrl = notifyUrl,
        )

        vm.ip should acceptSuperuserLogin(5432, "second-secret")
        vm.ip shouldNot acceptSuperuserLogin(5432, "first-secret")
    }

    @Test
    fun `only accepts tls connections when a server certificate is provided`(
        vm: LibvirtWrapper.LibVirtVm,
        @TempDir tempDir: Path,
    ) {
        val validUntil = Instant.now().plus(365, ChronoUnit.DAYS)
        val serverRootCa = CaUtils.generateRootCa("server root ca", validUntil)
        val serverCertificate = CaUtils.generateCertificate(serverRootCa, "postgres", validUntil)

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(
                PostgresStandaloneRole(
                    generateTestId(),
                    "/data",
                    "tls-secret",
                    serverCertificate = serverCertificate,
                ),
            ),
            notifyUrl,
        )

        val rootCaFile = tempDir.resolve("server-root-ca.crt").apply { writeText(serverRootCa.certificatePem) }

        vm.ip shouldNot acceptSuperuserLogin(5432, "tls-secret")
        vm.ip should
            acceptSuperuserLogin(
                5432,
                "tls-secret",
                sslProperties =
                    mapOf(
                        "sslmode" to "verify-ca",
                        "sslrootcert" to rootCaFile.toString(),
                    ),
            )
    }

    @Test
    fun `only accepts client certificates signed by the client ca when provided`(
        vm: LibvirtWrapper.LibVirtVm,
        @TempDir tempDir: Path,
    ) {
        val validUntil = Instant.now().plus(365, ChronoUnit.DAYS)
        val serverRootCa = CaUtils.generateRootCa("server root ca", validUntil)
        val serverCertificate = CaUtils.generateCertificate(serverRootCa, "postgres", validUntil)
        val clientRootCa = CaUtils.generateRootCa("client root ca", validUntil)
        val clientCertificate = CaUtils.generateCertificate(clientRootCa, "rds", validUntil)
        // Signed by the server CA, not the client CA, so it must be rejected.
        val wrongCaCertificate = CaUtils.generateCertificate(serverRootCa, "rds", validUntil)

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(
                PostgresStandaloneRole(
                    generateTestId(),
                    "/data",
                    "tls-secret",
                    serverCertificate = serverCertificate,
                    clientCaCertificate = clientRootCa.certificatePem,
                ),
            ),
            notifyUrl,
        )

        val rootCaFile = tempDir.resolve("server-root-ca.crt").apply { writeText(serverRootCa.certificatePem) }

        fun sslProperties(clientCert: CertificateWithKey?): Map<String, String> =
            buildMap {
                put("sslmode", "verify-ca")
                put("sslrootcert", rootCaFile.toString())
                clientCert?.let {
                    val name = "client-${System.identityHashCode(it)}"
                    val certFile = tempDir.resolve("$name.crt").apply { writeText(it.certificatePem) }
                    put("sslcert", certFile.toString())
                    put("sslkey", writePkcs8Key(tempDir, "$name.pk8", it.privateKeyPem).toString())
                }
            }

        vm.ip shouldNot acceptSuperuserLogin(5432, "tls-secret", sslProperties = sslProperties(null))
        vm.ip shouldNot acceptSuperuserLogin(5432, "tls-secret", sslProperties = sslProperties(wrongCaCertificate))
        vm.ip should acceptSuperuserLogin(5432, "tls-secret", sslProperties = sslProperties(clientCertificate))
    }

    // pgjdbc only reads client keys in PKCS#8 DER form, not the PEM from solidblocks-pki.
    private fun writePkcs8Key(
        dir: Path,
        name: String,
        privateKeyPem: String,
    ): Path {
        val pemKeyPair = PEMParser(StringReader(privateKeyPem)).use { it.readObject() } as PEMKeyPair
        val privateKey = JcaPEMKeyConverter().getKeyPair(pemKeyPair).private
        return dir.resolve(name).apply { writeBytes(privateKey.encoded) }
    }

    @Test
    fun `re-applying the role changes nothing`(vm: LibvirtWrapper.LibVirtVm) {
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile)
        val role = PostgresStandaloneRole(generateTestId(), "/data", "idempotent-secret")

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
    fun `auto starts after reboot`(
        vm: LibvirtWrapper.LibVirtVm,
        testBed: LibVirtVmTestbed,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(PostgresStandaloneRole(generateTestId(), "/data", "first-secret")),
            notifyUrl,
        )

        vm.ip.postgresConnection(5432, "rds", "first-secret").apply {
            createDogsTable()
            insertDog("rex")
        }

        val rebootedVm = testBed.reboot(vm)
        rebootedVm.ip.postgresConnection(5432, "rds", "first-secret") should containDog("rex")
    }
}
