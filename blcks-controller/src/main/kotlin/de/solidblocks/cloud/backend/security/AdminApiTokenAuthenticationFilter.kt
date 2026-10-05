package de.solidblocks.cloud.backend.security

import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.Authentication
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.stereotype.Component

@Component
class AdminApiTokenAuthenticationFilter(
    private val adminApiToken: AdminApiToken,
) : SchemeTokenAuthenticationFilter(SCHEME) {
    private val adminPaths = PathPatternRequestMatcher.withDefaults().matcher(ADMIN_PATHS)

    override fun authenticate(
        token: String,
        request: HttpServletRequest,
    ): Authentication? {
        if (!adminPaths.matches(request)) {
            return null
        }

        return SolidblocksAdminAuthenticationToken().takeIf { adminApiToken.matches(token) }
    }

    companion object {
        const val SCHEME = "Admin"

        const val ADMIN_PATHS = "/api/v1/admin/**"
    }
}
