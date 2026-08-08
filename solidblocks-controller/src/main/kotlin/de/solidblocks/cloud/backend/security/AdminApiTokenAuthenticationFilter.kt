package de.solidblocks.cloud.backend.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Authenticates a request carrying the admin API token in the `Authorization`
 * header using the dedicated `Admin` scheme (`Authorization: Admin <token>`).
 * The distinct scheme keeps the token out of the OAuth2 resource server's
 * `Bearer` flow, so user JWTs and the admin token never collide.
 *
 * When the token matches, a [SolidblocksAdminAuthenticationToken] (principal
 * [SolidblocksAdminPrincipal]) is placed on the security context. A missing or
 * non-matching header is left untouched so the request falls through to the JWT
 * resource server (and ultimately the standard 401 handling).
 */
@Component
class AdminApiTokenAuthenticationFilter(
    private val adminApiToken: AdminApiToken,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val token = extractToken(request)

        if (token != null && adminApiToken.matches(token)) {
            SecurityContextHolder.getContext().authentication = SolidblocksAdminAuthenticationToken()
        }
        filterChain.doFilter(request, response)
    }

    private fun extractToken(request: HttpServletRequest): String? {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION) ?: return null
        if (!header.startsWith(SCHEME_PREFIX)) return null
        return header.substring(SCHEME_PREFIX.length).trim().ifBlank { null }
    }

    companion object {
        const val SCHEME = "Admin"
        const val SCHEME_PREFIX = "$SCHEME "
    }
}
