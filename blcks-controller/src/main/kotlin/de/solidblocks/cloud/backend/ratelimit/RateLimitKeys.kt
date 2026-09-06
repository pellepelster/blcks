package de.solidblocks.cloud.backend.ratelimit

import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat

/**
 * Turns what a limit counts per - a client address, an email address - into an opaque key.
 *
 * Both are PII, and a bucket needs no more than "the same caller as before", so nothing beyond
 * this class holds the value: a heap dump, a thread dump or a log line of the limiter carries the
 * digest. The salt is new for every process, so a digest is comparable inside one run and means
 * nothing outside it - it cannot be looked up against a list of addresses.
 */
class RateLimitKeys(
    private val salt: ByteArray = randomSalt(),
) {
    /** Case and surrounding space do not make a different address, so they do not make a different key. */
    fun forEmail(email: String): String = digest("email:${email.trim().lowercase()}")

    /**
     * IPv4 counts per address; IPv6 counts per /64, because a single client is usually given a
     * whole prefix and would otherwise get a fresh bucket for every address in it.
     *
     * [address] is what the servlet container reports as the peer, which is a literal and never a
     * name. An address it cannot parse is still a key of its own - the caller keeps a limit rather
     * than an exception.
     */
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
        /**
         * Only a literal is handed to `InetAddress.getByName`, which asks a name server for
         * anything else and would make a key cost a lookup. A dotted quad is one; so is anything
         * holding a colon, which no hostname may.
         */
        private val IPV4_LITERAL = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val IPV6_LITERAL = Regex("^[0-9a-fA-F.:]*:[0-9a-fA-F.:]*$")

        private const val IPV6_BYTES = 16

        /** A /64, the prefix a single client is normally given. */
        private const val IPV6_PREFIX_BYTES = 8

        private const val SALT_BYTES = 32

        private fun randomSalt() = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
    }
}
