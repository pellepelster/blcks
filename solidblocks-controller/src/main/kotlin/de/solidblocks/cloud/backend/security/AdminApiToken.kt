package de.solidblocks.cloud.backend.security

import java.security.MessageDigest

class AdminApiToken(
    private val token: String,
) {
    fun matches(candidate: String): Boolean = MessageDigest.isEqual(token.toByteArray(), candidate.toByteArray())
}
