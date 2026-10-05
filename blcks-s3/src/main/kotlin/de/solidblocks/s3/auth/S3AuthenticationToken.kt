package de.solidblocks.s3.auth

import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

class S3AuthenticationToken(
    val accessKeyId: String,
) : AbstractAuthenticationToken(listOf(SimpleGrantedAuthority("ROLE_S3"))) {
    init {
        isAuthenticated = true
    }

    override fun getCredentials() = null

    override fun getPrincipal() = accessKeyId
}
