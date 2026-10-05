package de.solidblocks.cloud.backend.security

import de.solidblocks.base.SolidblocksApiAddresses
import de.solidblocks.cloud.backend.server.ServerService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpMethod
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Component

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

        const val EVENTS_PATH = SolidblocksApiAddresses.EVENTS_PATH
        const val CYCLONEDX_REPORT_PATH = SolidblocksApiAddresses.CYCLONEDX_REPORT_PATH
        const val SPDX_REPORT_PATH = SolidblocksApiAddresses.SPDX_REPORT_PATH

        val SERVER_PATHS = setOf(EVENTS_PATH, CYCLONEDX_REPORT_PATH, SPDX_REPORT_PATH)
    }
}
