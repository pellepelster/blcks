package de.solidblocks.backend.admin

import de.solidblocks.backend.admin.model.AdminRegisterRequest
import de.solidblocks.backend.admin.model.AdminRegisterResponse
import de.solidblocks.backend.admin.model.AdminWhoamiResponse
import de.solidblocks.backend.register.RegistrationService
import de.solidblocks.backend.security.SolidblocksAdminPrincipal
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Admin-only endpoints, reachable solely with the admin API token
 * (`Authorization: Admin <token>`). Access is restricted to the `ROLE_ADMIN`
 * authority in the security config, so only the admin token — which carries that
 * role — can reach these endpoints; the principal is always a
 * [SolidblocksAdminPrincipal].
 */
@RestController
@RequestMapping("/api/v1/admin")
class AdminController(
    private val registrationService: RegistrationService,
) {
    @Operation(operationId = "adminWhoami")
    @GetMapping(value = ["/whoami"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun whoami(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
    ): AdminWhoamiResponse = AdminWhoamiResponse(principal = "admin")

    /**
     * Registers a tenant and its initial user with a ready-to-use password,
     * skipping the public registration's email/password activation flow.
     */
    @Operation(operationId = "adminRegister")
    @PostMapping(
        value = ["/register"],
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun register(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: AdminRegisterRequest,
    ): AdminRegisterResponse {
        val registered = registrationService.registerActive(request.name, request.email, request.password)
        return AdminRegisterResponse(registered.name, registered.email)
    }
}
