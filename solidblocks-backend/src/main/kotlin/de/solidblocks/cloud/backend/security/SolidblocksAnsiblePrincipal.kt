package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

/**
 * The authenticated caller when access is granted via a server's ansible api
 * secret (`Authorization: Ansible <token>`). Identifies the server whose secret
 * was presented, so received events can be attributed to it. Controllers read it
 * via `@AuthenticationPrincipal SolidblocksAnsiblePrincipal`.
 */
data class SolidblocksAnsiblePrincipal(
    val server: ServerId,
    val serverName: ServerName,
) : SolidblocksPrincipal

/**
 * Authentication backing [SolidblocksAnsiblePrincipal]. Carries the `ROLE_ANSIBLE`
 * authority, which grants access to the ansible events endpoint and nothing else.
 */
class SolidblocksAnsibleAuthenticationToken(
    private val principal: SolidblocksAnsiblePrincipal,
) : AbstractAuthenticationToken(listOf(SimpleGrantedAuthority(ANSIBLE_ROLE))) {
    init {
        isAuthenticated = true
    }

    override fun getCredentials(): Any? = null

    override fun getPrincipal(): Any = principal

    override fun getName(): String = principal.serverName.name

    companion object {
        const val ANSIBLE_ROLE = "ROLE_ANSIBLE"
    }
}
