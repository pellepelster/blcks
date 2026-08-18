package de.solidblocks.cloud.backend.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Authenticates a request carrying a token in the `Authorization` header under a dedicated
 * [scheme] (`Authorization: <scheme> <token>`). A scheme of its own keeps these tokens out of
 * the OAuth2 resource server's `Bearer` flow, so they never collide with user JWTs.
 *
 * A missing or non-matching header, and a token [authenticate] does not recognise, are left
 * untouched so the request falls through to the JWT resource server (and ultimately the
 * standard 401 handling).
 */
abstract class SchemeTokenAuthenticationFilter(
    private val scheme: String,
) : OncePerRequestFilter() {
    private val prefix = "$scheme "

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        extractToken(request)?.let { token ->
            authenticate(token, request)?.let {
                SecurityContextHolder.getContext().authentication = it
            }
        }
        filterChain.doFilter(request, response)
    }

    /** The authentication to place on the context for [token], or null when it is not accepted. */
    protected abstract fun authenticate(
        token: String,
        request: HttpServletRequest,
    ): Authentication?

    private fun extractToken(request: HttpServletRequest): String? {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION) ?: return null
        if (!header.startsWith(prefix)) return null
        return header.substring(prefix.length).trim().ifBlank { null }
    }
}
