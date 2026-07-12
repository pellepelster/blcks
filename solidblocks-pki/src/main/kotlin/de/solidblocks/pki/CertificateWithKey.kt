package de.solidblocks.pki

data class CertificateWithKey(
    val certificatePem: String,
    val privateKeyPem: String,
) {
    override fun toString() = "CertificateWithKey(certificatePem=$certificatePem, privateKeyPem=***)"
}
