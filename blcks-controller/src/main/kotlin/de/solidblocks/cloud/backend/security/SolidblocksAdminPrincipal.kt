package de.solidblocks.cloud.backend.security

import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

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
