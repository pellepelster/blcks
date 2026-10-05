package de.solidblocks.cloud.backend.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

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
