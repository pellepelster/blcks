package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.controller.tenant.register.model.RegisterRequest
import de.solidblocks.cloud.controller.tenant.register.model.RegisterResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping(
    "/api/v1",
    consumes = [MediaType.APPLICATION_JSON_VALUE],
    produces = [MediaType.APPLICATION_JSON_VALUE],
)
class RegisterController(
    private val registrationService: RegistrationService,
) {
    @Operation(operationId = "register")
    @PostMapping(value = ["/register"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Registration succeeded"),
        ApiResponse(
            responseCode = "400",
            description = "Validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun register(
        @RequestBody request: RegisterRequest,
    ): RegisterResponse {
        val registered = registrationService.register(request.name, request.email)
        return RegisterResponse(registered.name, registered.email)
    }
}
