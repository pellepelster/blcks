package de.solidblocks.cloud.backend.security

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

/**
 * The authenticated caller when access is granted via the api secret of a server
 * (`Authorization: Server <token>`). Identifies the server whose secret was
 * presented, so what the machine reports - its ansible events, the SBOM of what it
 * has installed - is attributed to it. Controllers read it via
 * `@AuthenticationPrincipal SolidblocksServerPrincipal`.
 */
data class SolidblocksServerPrincipal(
    val server: ServerId,
    val serverName: ServerName,
) : SolidblocksPrincipal

/**
 * Authentication backing [SolidblocksServerPrincipal]. Carries the `ROLE_SERVER`
 * authority, which grants access to the endpoints a machine reports on
 * (`ServerApiTokenAuthenticationFilter.SERVER_PATHS`) and to nothing else.
 */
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
