package de.solidblocks.cloud.backend.security

import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.Authentication
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.stereotype.Component

/**
 * Authenticates a request carrying the admin API token under the `Admin` scheme
 * (`Authorization: Admin <token>`). A matching token puts a
 * [SolidblocksAdminAuthenticationToken] on the security context.
 *
 * Only a request under [ADMIN_PATHS] is authenticated. The authorization rules let any
 * authenticated request through, so this pattern is what keeps the admin token off the rest of the
 * api: any other path leaves the context unauthenticated and answers 401. The `hasRole("ADMIN")`
 * rule on [ADMIN_PATHS] keeps other callers out.
 */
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

        /**
         * Every path the admin token opens, and all of what it opens. `SecurityConfig` restricts
         * the same pattern to `ROLE_ADMIN`, so the path this filter authenticates and the path the
         * rule guards cannot drift apart.
         */
        const val ADMIN_PATHS = "/api/v1/admin/**"
    }
}
