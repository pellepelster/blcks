package de.solidblocks.cloud.backend.security

import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

/**
 * The authenticated caller when access comes from the admin API token rather than a user JWT. There
 * is one admin identity, so the principal carries no per-caller state: its presence on the security
 * context means the request carried the admin token. Controllers read it with
 * `@AuthenticationPrincipal SolidblocksAdminPrincipal`.
 */
object SolidblocksAdminPrincipal : SolidblocksPrincipal

class SolidblocksAdminAuthenticationToken : AbstractAuthenticationToken(listOf(SimpleGrantedAuthority(ADMIN_ROLE))) {
    init {
        isAuthenticated = true
    }

    override fun getCredentials(): Any? = null

    override fun getPrincipal(): Any = SolidblocksAdminPrincipal

    override fun getName(): String = "admin"

    companion object {
        const val ADMIN_ROLE = "ROLE_ADMIN"
    }
}
