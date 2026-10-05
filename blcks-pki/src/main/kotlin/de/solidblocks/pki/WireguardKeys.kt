package de.solidblocks.pki

import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.SecureRandom
import java.util.Base64

data class WireguardKeyPair(
    val privateKey: String,
    val publicKey: String,
)

object WireguardKeys {
    private val random = SecureRandom()

    fun generate(): WireguardKeyPair {
        val privateKey = ByteArray(X25519.SCALAR_SIZE)
        random.nextBytes(privateKey)
        clamp(privateKey)

        return WireguardKeyPair(encode(privateKey), encode(publicKeyBytes(privateKey)))
    }

    fun publicKeyOf(privateKey: String): String = encode(publicKeyBytes(decode(privateKey)))

    fun requireValidKey(key: String) {
        val decoded = decode(key)
        require(decoded.size == X25519.SCALAR_SIZE) {
            "a wireguard key is ${X25519.SCALAR_SIZE} bytes, '$key' is ${decoded.size}"
        }
    }

    fun isValidKey(key: String): Boolean =
        try {
            requireValidKey(key)
            true
        } catch (e: IllegalArgumentException) {
            false
        }

    private fun clamp(key: ByteArray) {
        key[0] = (key[0].toInt() and 248).toByte()
        key[31] = ((key[31].toInt() and 127) or 64).toByte()
    }

    private fun publicKeyBytes(privateKey: ByteArray): ByteArray {
        require(privateKey.size == X25519.SCALAR_SIZE) {
            "a wireguard key is ${X25519.SCALAR_SIZE} bytes, got ${privateKey.size}"
        }

        val publicKey = ByteArray(X25519.POINT_SIZE)
        X25519.scalarMultBase(privateKey, 0, publicKey, 0)
        return publicKey
    }

    private fun encode(key: ByteArray): String = Base64.getEncoder().encodeToString(key)

    private fun decode(key: String): ByteArray =
        try {
            Base64.getDecoder().decode(key)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("'$key' is not a base64 wireguard key", e)
        }
}
