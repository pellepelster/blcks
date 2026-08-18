package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.backend.server.ServerService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpMethod
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Component

/**
 * Authenticates ansible event callbacks carrying a server's api secret under the `Ansible`
 * scheme (`Authorization: Ansible <token>`), mirroring [AdminApiTokenAuthenticationFilter].
 *
 * The filter only ever authenticates the events endpoint itself: an ansible token must not
 * grant access to anything else, and since the authorization rules allow any authenticated
 * request through, restricting the paths here is what enforces that. The `hasRole("ANSIBLE")`
 * rule on the endpoint is the complementary layer that keeps other callers out.
 */
@Component
class AnsibleApiTokenAuthenticationFilter(
    private val serverService: ServerService,
) : SchemeTokenAuthenticationFilter(SCHEME) {
    override fun authenticate(
        token: String,
        request: HttpServletRequest,
    ): Authentication? {
        if (!isEventsRequest(request)) {
            return null
        }

        return serverService.resolveApiSecret(token)?.let {
            SolidblocksAnsibleAuthenticationToken(SolidblocksAnsiblePrincipal(it.id, it.name))
        }
    }

    private fun isEventsRequest(request: HttpServletRequest): Boolean =
        request.method == HttpMethod.POST.name() && request.requestURI == EVENTS_PATH

    companion object {
        const val SCHEME = "Ansible"
        const val EVENTS_PATH = "/api/v1/ansible/events"
    }
}
