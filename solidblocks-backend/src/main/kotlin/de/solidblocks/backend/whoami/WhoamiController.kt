package de.solidblocks.backend.whoami

import de.solidblocks.backend.whoami.model.WhoamiResponse
import org.springframework.http.MediaType
import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1")
class WhoamiController {
    @GetMapping(value = ["/whoami"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun whoami(authentication: Authentication?): WhoamiResponse {
        val jwt = (authentication as? JwtAuthenticationToken)?.token
        return WhoamiResponse(
            authenticated = jwt != null,
            username = jwt?.getClaimAsString("preferred_username"),
        )
    }
}
