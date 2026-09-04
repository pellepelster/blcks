package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.backend.server.ServerService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpMethod
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Component

/**
 * Authenticates a machine that carries the api secret of its server under the `Server` scheme
 * (`Authorization: Server <token>`), mirroring [AdminApiTokenAuthenticationFilter].
 *
 * The scheme names the caller, not what it sends: a machine reports with the one secret it has,
 * whether the report is an ansible event or the SBOM of what it has installed.
 *
 * The filter authenticates a POST to one of [SERVER_PATHS] and nothing else. The secret of a
 * server must not reach the rest of the api, and since the authorization rules let any
 * authenticated request through, this list is what enforces that: a request to any other path
 * leaves the context unauthenticated even when the secret is valid. The `hasRole("ANSIBLE")` rule
 * on each of these endpoints is the complementary layer that keeps other callers out.
 */
@Component
class ServerApiTokenAuthenticationFilter(
    private val serverService: ServerService,
) : SchemeTokenAuthenticationFilter(SCHEME) {
    override fun authenticate(
        token: String,
        request: HttpServletRequest,
    ): Authentication? {
        if (!isServerRequest(request)) {
            return null
        }

        return serverService.resolveApiSecret(token)?.let {
            SolidblocksAnsibleAuthenticationToken(SolidblocksAnsiblePrincipal(it.id, it.name))
        }
    }

    private fun isServerRequest(request: HttpServletRequest): Boolean =
        request.method == HttpMethod.POST.name() && request.requestURI in SERVER_PATHS

    companion object {
        const val SCHEME = "Server"
        const val EVENTS_PATH = "/api/v1/ansible/events"
        const val CYCLONEDX_REPORT_PATH = "/api/v1/syft/reports/cyclonedx"
        const val SPDX_REPORT_PATH = "/api/v1/syft/reports/spdx"

        /**
         * Every path the api secret of a server opens, and the whole of what it opens.
         *
         * Add a path here only together with a rule in `SecurityConfig` that gives it the same
         * role, and only where the caller is the machine itself.
         */
        val SERVER_PATHS = setOf(EVENTS_PATH, CYCLONEDX_REPORT_PATH, SPDX_REPORT_PATH)
    }
}
