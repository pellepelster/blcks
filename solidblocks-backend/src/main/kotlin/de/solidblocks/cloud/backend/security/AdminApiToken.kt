package de.solidblocks.cloud.backend.security

import java.security.MessageDigest

/**
 * The resolved admin API token (configured or generated). Holds the secret and
 * compares candidate values against it in constant time so authentication does
 * not leak the token through timing.
 */
class AdminApiToken(
    private val token: String,
) {
    fun matches(candidate: String): Boolean = MessageDigest.isEqual(token.toByteArray(), candidate.toByteArray())
}
