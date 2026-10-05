package de.solidblocks.cloud.backend.ratelimit

import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat

class RateLimitKeys(
    private val salt: ByteArray = randomSalt(),
) {
    fun forEmail(email: String): String = digest("email:${email.trim().lowercase()}")

    fun forAddress(address: String): String = digest("address:${normalizeAddress(address)}")

    private fun digest(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        return HexFormat.of().formatHex(digest.digest(value.toByteArray()))
    }

    private fun normalizeAddress(address: String): String {
        val literal = address.substringBefore('%').removeSurrounding("[", "]")
        if (!literal.matches(IPV4_LITERAL) && !literal.matches(IPV6_LITERAL)) {
            return address
        }

        val bytes = runCatching { InetAddress.getByName(literal).address }.getOrNull() ?: return address
        return if (bytes.size == IPV6_BYTES) {
            HexFormat.of().formatHex(bytes.copyOf(IPV6_PREFIX_BYTES))
        } else {
            HexFormat.of().formatHex(bytes)
        }
    }

    companion object {
        private val IPV4_LITERAL = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val IPV6_LITERAL = Regex("^[0-9a-fA-F.:]*:[0-9a-fA-F.:]*$")

        private const val IPV6_BYTES = 16

        private const val IPV6_PREFIX_BYTES = 8

        private const val SALT_BYTES = 32

        private fun randomSalt() = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
    }
}
