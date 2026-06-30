package de.solidblocks.cloud.backend.security

import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

/**
 * The authenticated caller when access is granted via the admin API token rather
 * than a user JWT. There is a single admin identity, so this principal carries no
 * per-caller state — its presence on the security context means the request was
 * authenticated with the configured (or generated) admin token. Controllers can
 * read it via `@AuthenticationPrincipal SolidblocksAdminPrincipal`.
 */
object SolidblocksAdminPrincipal

/**
 * Authentication backing [SolidblocksAdminPrincipal]. Carries the `ROLE_ADMIN`
 * authority so admin endpoints can be scoped to it.
 */
class SolidblocksAdminAuthenticationToken :
    AbstractAuthenticationToken(listOf(SimpleGrantedAuthority(ADMIN_ROLE))),
    SolidblocksPrincipal {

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
