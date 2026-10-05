package de.solidblocks.cloud.backend.security

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

data class SolidblocksServerPrincipal(
    val server: ServerId,
    val serverName: ServerName,
) : SolidblocksPrincipal

class SolidblocksServerAuthenticationToken(
    private val principal: SolidblocksServerPrincipal,
) : AbstractAuthenticationToken(listOf(SimpleGrantedAuthority(SERVER_ROLE))) {
    init {
        isAuthenticated = true
    }

    override fun getCredentials(): Any? = null

    override fun getPrincipal(): Any = principal

    override fun getName(): String = principal.serverName.name

    companion object {
        const val SERVER_ROLE = "ROLE_SERVER"
    }
}
