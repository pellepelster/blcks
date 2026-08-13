package de.solidblocks.pki

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import java.security.SignatureException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.temporal.ChronoUnit

class CaUtilsTest {
    private val validUntil = Instant.now().plus(365, ChronoUnit.DAYS)

    @Test
    fun `root ca is self-signed with cA=true`() {
        val rootCa = CaUtils.generateRootCa("test-ca", validUntil)

        val certificate = parseCertificate(rootCa.certificatePem)
        certificate.verify(certificate.publicKey)
        certificate.basicConstraints shouldBeGreaterThanOrEqual 0
        certificate.subjectX500Principal shouldBe certificate.issuerX500Principal
        certificate.subjectX500Principal.name shouldBe "CN=test-ca"
        certificate.keyUsage[5] shouldBe true
    }

    @Test
    fun `root ca uses an elliptic curve key`() {
        val rootCa = CaUtils.generateRootCa("test-ca", validUntil)

        val certificate = parseCertificate(rootCa.certificatePem)
        certificate.publicKey.algorithm shouldBe "EC"
        certificate.sigAlgName.uppercase() shouldBe "SHA256WITHECDSA"
        rootCa.privateKeyPem shouldStartWith "-----BEGIN EC PRIVATE KEY-----"
    }

    @Test
    fun `leaf certificate verifies against the root ca`() {
        val rootCa = CaUtils.generateRootCa("test-ca", validUntil)
        val leaf = CaUtils.generateCertificate(rootCa, "server.blcks.local", validUntil)

        val rootCaCertificate = parseCertificate(rootCa.certificatePem)
        val leafCertificate = parseCertificate(leaf.certificatePem)

        leafCertificate.verify(rootCaCertificate.publicKey)
        leafCertificate.issuerX500Principal shouldBe rootCaCertificate.subjectX500Principal
        leafCertificate.subjectX500Principal.name shouldBe "CN=server.blcks.local"
        leafCertificate.basicConstraints shouldBe -1

        val otherCa = CaUtils.generateRootCa("other-ca", validUntil)
        shouldThrow<SignatureException> {
            leafCertificate.verify(parseCertificate(otherCa.certificatePem).publicKey)
        }
    }

    @Test
    fun `validity dates are honored`() {
        val rootCa = CaUtils.generateRootCa("test-ca", validUntil)

        val certificate = parseCertificate(rootCa.certificatePem)
        certificate.notAfter.toInstant() shouldBe validUntil.truncatedTo(ChronoUnit.SECONDS)
        certificate.notBefore
            .toInstant()
            .isBefore(Instant.now()) shouldBe true
        certificate.checkValidity()
    }

    @Test
    fun `leaf certificate contains requested subject alternative names`() {
        val rootCa = CaUtils.generateRootCa("test-ca", validUntil)
        val leaf =
            CaUtils.generateCertificate(
                rootCa,
                "server.blcks.local",
                validUntil,
                listOf("server.blcks.local", "example.com"),
            )

        val dnsNames = parseCertificate(leaf.certificatePem).subjectAlternativeNames.map { it[1] }
        dnsNames shouldContainExactly listOf("server.blcks.local", "example.com")
    }

    @Test
    fun `certificate and private key are pem encoded`() {
        val rootCa = CaUtils.generateRootCa("test-ca", validUntil)

        rootCa.certificatePem shouldStartWith "-----BEGIN CERTIFICATE-----"
        rootCa.privateKeyPem shouldStartWith "-----BEGIN EC PRIVATE KEY-----"
    }

    @Test
    fun `generateCertificate rejects input that is not pem encoded`() {
        shouldThrow<IllegalArgumentException> {
            CaUtils.generateCertificate(CertificateWithKey("not a cert", "not a key"), "server", validUntil)
        }
    }

    @Test
    fun `toString does not expose the private key`() {
        val rootCa = CaUtils.generateRootCa("test-ca", validUntil)

        val privateKeyBody = rootCa.privateKeyPem.lines().first { it.isNotBlank() && !it.startsWith("-----") }
        rootCa.toString() shouldNotContain privateKeyBody
        rootCa.toString() shouldContain "BEGIN CERTIFICATE"
    }

    @Test
    fun `two certificates get distinct serial numbers`() {
        val first = CaUtils.generateRootCa("test-ca", validUntil)
        val second = CaUtils.generateRootCa("test-ca", validUntil)

        parseCertificate(first.certificatePem).serialNumber shouldNotBe
            parseCertificate(second.certificatePem).serialNumber
    }

    private fun parseCertificate(pem: String) =
        CertificateFactory.getInstance("X.509").generateCertificate(pem.byteInputStream()) as X509Certificate
}
