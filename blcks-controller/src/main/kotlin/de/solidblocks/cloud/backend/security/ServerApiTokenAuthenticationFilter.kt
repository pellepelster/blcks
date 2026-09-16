package de.solidblocks.cloud.backend.security

import de.solidblocks.base.SolidblocksApiAddresses
import de.solidblocks.cloud.backend.server.ServerService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpMethod
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Component

/**
 * Authenticates a machine carrying the api token of its server under the `Server` scheme
 * (`Authorization: Server <resourceId>:<secret>`), like [AdminApiTokenAuthenticationFilter]. The
 * resource id selects the one server whose secret is compared; see [ServerService.resolveApiToken].
 *
 * The scheme names the caller, not what it sends: a machine reports with the one secret it has,
 * whether that is an ansible event or an SBOM.
 *
 * Only a POST to one of [SERVER_PATHS] is authenticated. The authorization rules let any
 * authenticated request through, so this list is what keeps a server's secret off the rest of the
 * api: any other path leaves the context unauthenticated. The `hasRole("SERVER")` rule on each
 * endpoint keeps other callers out.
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

        return serverService.resolveApiToken(token)?.let {
            SolidblocksServerAuthenticationToken(SolidblocksServerPrincipal(it.id, it.name))
        }
    }

    private fun isServerRequest(request: HttpServletRequest): Boolean =
        request.method == HttpMethod.POST.name() && request.requestURI in SERVER_PATHS

    companion object {
        const val SCHEME = "Server"

        // the same constants the urls a machine is given are built from, so the path it posts to
        // and the path this filter admits cannot drift apart
        const val EVENTS_PATH = SolidblocksApiAddresses.EVENTS_PATH
        const val CYCLONEDX_REPORT_PATH = SolidblocksApiAddresses.CYCLONEDX_REPORT_PATH
        const val SPDX_REPORT_PATH = SolidblocksApiAddresses.SPDX_REPORT_PATH

        /**
         * Every path the api secret of a server opens, and all of what it opens. Add one only with
         * a matching rule in `SecurityConfig`, and only where the caller is the machine itself.
         */
        val SERVER_PATHS = setOf(EVENTS_PATH, CYCLONEDX_REPORT_PATH, SPDX_REPORT_PATH)
    }
}
