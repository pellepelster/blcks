package de.solidblocks.base

import java.security.SecureRandom
import java.util.Base64

object RandomSecrets {
    private val random = SecureRandom()

    private const val DEFAULT_BYTES = 32

    fun urlSafeToken(bytes: Int = DEFAULT_BYTES): String = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(bytes))

    fun hexKey(bytes: Int = DEFAULT_BYTES): String = randomBytes(bytes).joinToString("") { "%02x".format(it) }

    private fun randomBytes(count: Int) = ByteArray(count).also { random.nextBytes(it) }
}
