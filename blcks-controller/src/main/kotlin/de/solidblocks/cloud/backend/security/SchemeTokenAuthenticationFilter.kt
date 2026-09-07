package de.solidblocks.cloud.backend.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Authenticates a request carrying a token in the `Authorization` header under its own [scheme]
 * (`Authorization: <scheme> <token>`), which keeps these tokens out of the OAuth2 resource server's
 * `Bearer` flow.
 *
 * A missing or non-matching header, and a token [authenticate] does not recognise, are left
 * untouched, so the request falls through to the JWT resource server and its 401 handling.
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
