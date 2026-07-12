package de.solidblocks.pki

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.StringReader
import java.io.StringWriter
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.time.Duration
import java.time.Instant
import java.util.Date

object CaUtils {
    private val provider = BouncyCastleProvider()
    private val secureRandom = SecureRandom()
    private val clockSkew = Duration.ofMinutes(5)

    fun generateRootCa(
        commonName: String,
        validUntil: Instant,
    ): CertificateWithKey {
        val keyPair = generateKeyPair()
        val name = X500Name("CN=$commonName")

        return buildCertificate(
            issuerName = name,
            subjectName = name,
            subjectKeyPair = keyPair,
            signingKey = keyPair.private,
            validUntil = validUntil,
        ) { builder, extensionUtils ->
            builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
            builder.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign))
            builder.addExtension(
                Extension.subjectKeyIdentifier,
                false,
                extensionUtils.createSubjectKeyIdentifier(keyPair.public),
            )
        }
    }

    fun generateCertificate(
        rootCa: CertificateWithKey,
        commonName: String,
        validUntil: Instant,
        subjectAlternativeNames: List<String> = emptyList(),
    ): CertificateWithKey {
        val issuerCertificate = parseCertificate(rootCa.certificatePem)
        val keyPair = generateKeyPair()

        return buildCertificate(
            issuerName = issuerCertificate.subject,
            subjectName = X500Name("CN=$commonName"),
            subjectKeyPair = keyPair,
            signingKey = parsePrivateKey(rootCa.privateKeyPem),
            validUntil = validUntil,
        ) { builder, extensionUtils ->
            builder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
            builder.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature))
            builder.addExtension(
                Extension.extendedKeyUsage,
                false,
                ExtendedKeyUsage(arrayOf(KeyPurposeId.id_kp_serverAuth, KeyPurposeId.id_kp_clientAuth)),
            )
            builder.addExtension(
                Extension.subjectKeyIdentifier,
                false,
                extensionUtils.createSubjectKeyIdentifier(keyPair.public),
            )
            builder.addExtension(
                Extension.authorityKeyIdentifier,
                false,
                extensionUtils.createAuthorityKeyIdentifier(issuerCertificate.subjectPublicKeyInfo),
            )
            if (subjectAlternativeNames.isNotEmpty()) {
                val generalNames =
                    GeneralNames(
                        subjectAlternativeNames.map { GeneralName(GeneralName.dNSName, it) }.toTypedArray(),
                    )
                builder.addExtension(Extension.subjectAlternativeName, false, generalNames)
            }
        }
    }

    private fun generateKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC", provider)
        generator.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        return generator.generateKeyPair()
    }

    private fun buildCertificate(
        issuerName: X500Name,
        subjectName: X500Name,
        subjectKeyPair: KeyPair,
        signingKey: PrivateKey,
        validUntil: Instant,
        addExtensions: (JcaX509v3CertificateBuilder, JcaX509ExtensionUtils) -> Unit,
    ): CertificateWithKey {
        val builder =
            JcaX509v3CertificateBuilder(
                issuerName,
                BigInteger(128, secureRandom),
                Date.from(Instant.now().minus(clockSkew)),
                Date.from(validUntil),
                subjectName,
                subjectKeyPair.public,
            )
        addExtensions(builder, JcaX509ExtensionUtils())

        val signer = JcaContentSignerBuilder("SHA256withECDSA").setProvider(provider).build(signingKey)
        val certificate = JcaX509CertificateConverter().setProvider(provider).getCertificate(builder.build(signer))

        return CertificateWithKey(asPem(certificate), asPem(subjectKeyPair.private))
    }

    private fun parseCertificate(pem: String): X509CertificateHolder =
        PEMParser(StringReader(pem)).use { it.readObject() } as? X509CertificateHolder
            ?: throw IllegalArgumentException("not a PEM encoded certificate")

    private fun parsePrivateKey(pem: String): PrivateKey {
        val keyPair =
            PEMParser(StringReader(pem)).use { it.readObject() } as? PEMKeyPair
                ?: throw IllegalArgumentException("not a PEM encoded private key")
        return JcaPEMKeyConverter().setProvider(provider).getKeyPair(keyPair).private
    }

    private fun asPem(obj: Any): String {
        val writer = StringWriter()
        JcaPEMWriter(writer).use { it.writeObject(obj) }
        return writer.toString()
    }
}
