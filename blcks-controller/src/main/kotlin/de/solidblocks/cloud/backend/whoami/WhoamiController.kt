package de.solidblocks.cloud.backend.whoami

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.whoami.model.WhoamiResponse
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class WhoamiController {
    @Operation(operationId = "whoami")
    @GetMapping(value = ["/whoami"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun whoami(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal?,
    ): WhoamiResponse =
        WhoamiResponse(
            authenticated = principal != null,
            username = principal?.email,
            tenant = principal?.tenantName?.name,
        )
}
