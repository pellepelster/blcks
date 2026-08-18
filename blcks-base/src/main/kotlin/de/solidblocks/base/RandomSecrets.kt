package de.solidblocks.base

import java.security.SecureRandom
import java.util.Base64

/**
 * Random material for generated tokens and keys.
 *
 * One [SecureRandom] for the process: it is thread-safe, and seeding a fresh instance per call is
 * the expensive part. The default of 32 bytes is what every caller wants - enough entropy that the
 * value is not guessable, whatever it ends up encoded as.
 */
object RandomSecrets {
    private val random = SecureRandom()

    private const val DEFAULT_BYTES = 32

    /** URL-safe unpadded base64, for values that travel in headers and urls (api tokens, keys). */
    fun urlSafeToken(bytes: Int = DEFAULT_BYTES): String = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(bytes))

    /** Lowercase hex, for values handed to tools that expect a hex-encoded key. */
    fun hexKey(bytes: Int = DEFAULT_BYTES): String = randomBytes(bytes).joinToString("") { "%02x".format(it) }

    private fun randomBytes(count: Int) = ByteArray(count).also { random.nextBytes(it) }
}
