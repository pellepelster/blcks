package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.backend.server.ServersService
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Authenticates ansible event callbacks carrying a server's api secret in the
 * `Authorization` header using the dedicated `Ansible` scheme
 * (`Authorization: Ansible <token>`), mirroring [AdminApiTokenAuthenticationFilter].
 *
 * The filter only ever authenticates the events endpoint itself: an ansible
 * token must not grant access to anything else, and since the authorization
 * rules allow any authenticated request through, restricting the paths here is
 * what enforces that. The `hasRole("ANSIBLE")` rule on the endpoint is the
 * complementary layer that keeps other callers out.
 *
 * A missing or non-matching header is left untouched so the request falls
 * through to the JWT resource server (and ultimately the standard 401 handling).
 */
@Component
class AnsibleApiTokenAuthenticationFilter(
    private val serversService: ServersService,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val token = extractToken(request)

        if (token != null && isEventsRequest(request)) {
            serversService.resolveApiSecret(token)?.let {
                SecurityContextHolder.getContext().authentication =
                    SolidblocksAnsibleAuthenticationToken(SolidblocksAnsiblePrincipal(it.id, it.name))
            }
        }
        filterChain.doFilter(request, response)
    }

    private fun isEventsRequest(request: HttpServletRequest): Boolean =
        request.method == HttpMethod.POST.name() && request.requestURI == EVENTS_PATH

    private fun extractToken(request: HttpServletRequest): String? {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION) ?: return null
        if (!header.startsWith(SCHEME_PREFIX)) return null
        return header.substring(SCHEME_PREFIX.length).trim().ifBlank { null }
    }

    companion object {
        const val SCHEME = "Ansible"
        const val SCHEME_PREFIX = "$SCHEME "
        const val EVENTS_PATH = "/api/v1/ansible/events"
    }
}
