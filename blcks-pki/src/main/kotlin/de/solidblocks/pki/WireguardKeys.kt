package de.solidblocks.pki

import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.SecureRandom
import java.util.Base64

/** A wireguard identity, in the base64 spelling wireguard itself reads and writes. */
data class WireguardKeyPair(
    val privateKey: String,
    val publicKey: String,
)

/**
 * The curve25519 keys a wireguard peer is identified by.
 *
 * This makes the key of a **server**. A device's key is made on the device and never travels, so
 * nothing here is ever used for one: two machines holding one key would fight over the endpoint a
 * server records for that peer, and neither tunnel would work.
 */
object WireguardKeys {
    private val random = SecureRandom()

    fun generate(): WireguardKeyPair {
        val privateKey = ByteArray(X25519.SCALAR_SIZE)
        random.nextBytes(privateKey)
        clamp(privateKey)

        return WireguardKeyPair(encode(privateKey), encode(publicKeyBytes(privateKey)))
    }

    /** The public half of [privateKey], for checking what is stored rather than storing it twice. */
    fun publicKeyOf(privateKey: String): String = encode(publicKeyBytes(decode(privateKey)))

    /**
     * Rejects anything that is not a wireguard key before it reaches the peer list of a machine.
     * A key arrives from a device rather than from here, so it is input, and a malformed one would
     * otherwise be found by wg-quick on the server long after the request that carried it.
     */
    fun requireValidKey(key: String) {
        val decoded = decode(key)
        require(decoded.size == X25519.SCALAR_SIZE) {
            "a wireguard key is ${X25519.SCALAR_SIZE} bytes, '$key' is ${decoded.size}"
        }
    }

    /**
     * The same check as [requireValidKey], as an answer rather than as a throw. For a caller that
     * takes the key from a request and has to report a bad one as invalid input of its own.
     */
    fun isValidKey(key: String): Boolean =
        try {
            requireValidKey(key)
            true
        } catch (e: IllegalArgumentException) {
            false
        }

    /**
     * The bit pattern curve25519 requires of a scalar: the low three bits cleared so it is a
     * multiple of the cofactor, and the high bits fixed so every key is the same length. X25519
     * clamps a scalar as it reads it, so this changes no result - it makes the stored key the one
     * `wg genkey` would have written, rather than one that only behaves like it.
     */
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
