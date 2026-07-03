package de.solidblocks.base

import org.springframework.security.crypto.codec.Hex
import org.springframework.security.crypto.encrypt.Encryptors
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** An encrypted secret at rest; decryption needs the key matching [keyVersion]. */
@OptIn(ExperimentalEncodingApi::class)
data class EncryptedSecret(
    val ciphertext: String,
    val salt: String,
    val keyVersion: Int,
) {
    fun decrypt(key: String): String = Encryptors.stronger(hexEncode(key), salt).decrypt(Base64.decode(ciphertext)).toString(Charsets.UTF_8)

    override fun toString() = "EncryptedSecret(keyVersion=$keyVersion)"

    companion object {
        fun encrypt(
            key: String,
            keyVersion: Int,
            plainText: String,
        ): EncryptedSecret {
            val salt = String(Hex.encode(ByteArray(16).also { SecureRandom.getInstanceStrong().nextBytes(it) }))
            return EncryptedSecret(
                Base64.encode(Encryptors.stronger(hexEncode(key), salt).encrypt(plainText.toByteArray())),
                salt,
                keyVersion,
            )
        }

        private fun hexEncode(key: String) = String(Hex.encode(key.toByteArray(Charsets.UTF_8)))
    }
}
