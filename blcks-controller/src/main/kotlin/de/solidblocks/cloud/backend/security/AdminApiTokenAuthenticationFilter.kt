package de.solidblocks.cloud.backend.security

import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Component

/**
 * Authenticates a request carrying the admin API token under the `Admin` scheme
 * (`Authorization: Admin <token>`).
 *
 * When the token matches, a [SolidblocksAdminAuthenticationToken] (principal
 * [SolidblocksAdminPrincipal]) is placed on the security context.
 */
@Component
class AdminApiTokenAuthenticationFilter(
    private val adminApiToken: AdminApiToken,
) : SchemeTokenAuthenticationFilter(SCHEME) {
    override fun authenticate(
        token: String,
        request: HttpServletRequest,
    ): Authentication? = SolidblocksAdminAuthenticationToken().takeIf { adminApiToken.matches(token) }

    companion object {
        const val SCHEME = "Admin"
    }
}
