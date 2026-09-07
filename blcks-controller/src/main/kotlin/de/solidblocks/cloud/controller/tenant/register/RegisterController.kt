package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.controller.tenant.register.model.RegisterRequest
import de.solidblocks.cloud.controller.tenant.register.model.RegisterResponse
import de.solidblocks.cloud.controller.tenant.register.model.ResendActivationEmailRequest
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/**
 * The only endpoints an unauthenticated caller can make this application do lasting work with, so
 * the only ones that count what a caller has done ([RegistrationRateLimiter]). The count is taken
 * before the work, from the peer address the servlet container reports - which is the caller's own
 * only because the application is configured to read the address the proxy forwards
 * (`server.forward-headers-strategy`).
 */
@RestController
@RequestMapping(
    "/api/v1",
    consumes = [MediaType.APPLICATION_JSON_VALUE],
    produces = [MediaType.APPLICATION_JSON_VALUE],
)
class RegisterController(
    private val registrationService: RegistrationService,
    private val rateLimiter: RegistrationRateLimiter,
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
        ApiResponse(
            responseCode = "429",
            description = "Too many registrations; the Retry-After header says for how long",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun register(
        httpRequest: HttpServletRequest,
        @RequestBody request: RegisterRequest,
    ): RegisterResponse {
        rateLimiter.checkRegister(httpRequest.remoteAddr, request.email)

        val registration = registrationService.register(request.name, request.email)
        return RegisterResponse(
            registration.user.name,
            registration.user.email,
            registration.activationEmailSent,
        )
    }

    /**
     * Sends the activation email again to an address that is still waiting for one.
     *
     * Answers 202 and an empty body whatever was found - the address is unknown, its user has
     * activated already, the email went out, the mail server refused it. The endpoint is public
     * and unauthenticated, so an answer that differed would tell anyone who asked which addresses
     * have an account here and which of them have used it.
     */
    @Operation(operationId = "resendActivationEmail")
    @PostMapping(value = ["/register/resend"])
    @ResponseStatus(HttpStatus.ACCEPTED)
    @ApiResponses(
        ApiResponse(responseCode = "202", description = "The request was accepted"),
        ApiResponse(
            responseCode = "429",
            description = "Too many requests; the Retry-After header says for how long",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun resendActivationEmail(
        httpRequest: HttpServletRequest,
        @RequestBody request: ResendActivationEmailRequest,
    ) {
        rateLimiter.checkResend(httpRequest.remoteAddr, request.email)
        registrationService.resendActivationEmail(request.email)
    }
}
