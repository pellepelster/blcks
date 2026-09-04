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
import de.solidblocks.cloud.ansible.kotest.shouldBeListeningOn
import de.solidblocks.cloud.ansible.kotest.shouldHaveServerMajorVersion
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.pki.CaUtils
import de.solidblocks.pki.CertificateWithKey
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNot
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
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
    fun `undeploys one instance and starts it again, leaving the other alone`(vm: LibvirtWrapper.LibVirtVm) {
        val alpha = PostgresStandaloneRole("alpha", "/data/a", "alpha-secret")
        val beta = PostgresStandaloneRole("beta", "/data/b", "beta-secret", port = 5433)
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey)

        Ansible().applyRoles(host, listOf(alpha, beta), notifyUrl)

        vm.ip isListeningOn 5432
        vm.ip isListeningOn 5433

        Ansible().applyRoles(host, listOf(alpha.undeployed(), beta), notifyUrl)

        // stopped now, and disabled so a reboot cannot bring it back: Debian starts a cluster
        // from start.conf, not from a systemd enablement
        vm.ip shouldNot shouldBeListeningOn(5432)
        ssh(vm, "systemctl is-active postgresql@18-alpha.service || true") shouldBe "inactive"
        ssh(vm, "cat /etc/postgresql/18/alpha/start.conf") shouldBe "disabled"

        // the instance beside it keeps running, and keeps its own start.conf
        vm.ip isListeningOn 5433
        vm.ip should acceptSuperuserLogin(5433, "beta-secret")
        ssh(vm, "cat /etc/postgresql/18/beta/start.conf") shouldBe "auto"

        // told to be present again, from the data that stayed on disk
        Ansible().applyRoles(host, listOf(alpha, beta), notifyUrl)

        vm.ip isListeningOn 5432
        vm.ip should acceptSuperuserLogin(5432, "alpha-secret")
        ssh(vm, "cat /etc/postgresql/18/alpha/start.conf") shouldBe "auto"
    }

    @Test
    fun `rotates superuser password`(vm: LibvirtWrapper.LibVirtVm) {
        val role = PostgresStandaloneRole(generateTestId(), "/data", "first-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role),
            notifyUrl,
        )
        vm.ip should acceptSuperuserLogin(5432, "first-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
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

    // pgjdbc only reads client keys in PKCS#8 DER form, not the PEM from blcks-pki.
    private fun writePkcs8Key(
        dir: Path,
        name: String,
        privateKeyPem: String,
    ): Path {
        val pemKeyPair = PEMParser(StringReader(privateKeyPem)).use { it.readObject() } as PEMKeyPair
        val privateKey = JcaPEMKeyConverter().getKeyPair(pemKeyPair).private
        return dir.resolve(name).apply { writeBytes(privateKey.encoded) }
    }

    /**
     * The server's own log, which is where everything it says goes: the journal only holds what
     * systemd says around a start. One json document per record, so a shipper reads a level, a
     * database and a SQLSTATE rather than a line of text, and readable by the postgres group,
     * because the shipper does not run as postgres.
     */
    @Test
    fun `writes its own log as json where a shipper can read it`(vm: LibvirtWrapper.LibVirtVm) {
        val role = PostgresStandaloneRole(generateTestId(), "/data", "log-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role),
            notifyUrl,
        )

        // a login that cannot succeed, so the instance has something to complain about
        vm.ip shouldNot acceptSuperuserLogin(5432, "not-the-password")

        val records =
            ssh(vm, "sudo sh -c 'cat ${role.logDir}/*.json'")
                .lines()
                .filter { it.isNotBlank() }
                .map { Json.parseToJsonElement(it).jsonObject }

        records.shouldNotBeEmpty()
        // the start-up the collector wrote, at the severity postgres calls its ordinary one
        records.any {
            it.string("error_severity") == "LOG" &&
                it.string("message")?.contains("ready to accept connections") == true
        } shouldBe true
        // and the refused login, which is the record a reader goes looking for
        records.any {
            it.string("error_severity") == "FATAL" &&
                it.string("message")?.contains("password authentication failed") == true
        } shouldBe true

        // the log directory belongs to postgres and its group; the shipper joins that group
        ssh(vm, "sudo stat -c %U:%G:%a ${role.logDir}") shouldBe "postgres:postgres:750"
        ssh(vm, "sudo sh -c 'stat -c %U:%G:%a ${role.logDir}/*.json'") shouldBe "postgres:postgres:640"
    }

    /**
     * The exporter the role installs beside the instance. It is given no connection string: the
     * role builds one from the superuser and the port it already holds, so a working `/metrics`
     * is also what says the credential reached it intact.
     */
    @Test
    fun `runs an exporter that answers the instance's metrics on the loopback`(vm: LibvirtWrapper.LibVirtVm) {
        val role = PostgresStandaloneRole(generateTestId(), "/data", "metrics-secret", exporterPort = 9187)

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role),
            notifyUrl,
        )

        // it authenticated and read the instance, rather than only answering its own up metric
        val metrics = ssh(vm, "curl -sf http://localhost:9187/metrics")
        metrics shouldContain "pg_up 1"
        metrics shouldContain "pg_stat_database_numbackends"

        // the loopback and nowhere else: the shipper that reads it runs on this machine
        ssh(vm, "curl -sf --max-time 5 http://${vm.ip}:9187/metrics >/dev/null 2>&1; echo ${'$'}?") shouldNotBe "0"

        // the connection string is a credential, readable by the account the unit runs as only
        ssh(vm, "sudo stat -c %U:%G:%a /etc/default/prometheus-postgres-exporter") shouldBe "root:prometheus:640"

        // an undeploy takes the exporter with the instance, credential included
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role.undeployed()),
            notifyUrl,
        )

        ssh(vm, "systemctl is-active prometheus-postgres-exporter.service || true") shouldBe "inactive"
        ssh(vm, "test -e /etc/default/prometheus-postgres-exporter; echo ${'$'}?") shouldBe "1"
    }

    /** One unit and one environment file ship with the package, so two instances cannot share it. */
    @Test
    fun `refuses to run an exporter for two instances of one host`(vm: LibvirtWrapper.LibVirtVm) {
        val roles =
            listOf(
                PostgresStandaloneRole("alpha", "/data/a", "alpha-secret", exporterPort = 9187),
                PostgresStandaloneRole("beta", "/data/b", "beta-secret", port = 5433, exporterPort = 9187),
            )

        shouldThrow<IllegalStateException> {
            Ansible().applyRoles(
                Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
                roles,
                notifyUrl,
            )
        }
    }

    private fun JsonObject.string(name: String) = this[name]?.jsonPrimitive?.contentOrNull

    @Test
    fun `re-applying the role changes nothing`(vm: LibvirtWrapper.LibVirtVm) {
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey)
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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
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
