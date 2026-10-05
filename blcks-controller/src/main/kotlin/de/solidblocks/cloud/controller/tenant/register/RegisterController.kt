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
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.Locale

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
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Registration succeeded"),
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

        val registration =
            registrationService.register(
                request.name,
                request.email,
                emailLocale(httpRequest.getHeader(HttpHeaders.ACCEPT_LANGUAGE)),
            )
        return RegisterResponse(
            registration.user.name,
            registration.user.email,
            registration.activationEmailSent,
        )
    }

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

val EMAIL_LOCALES = listOf("en", "de")

fun emailLocale(header: String?): String? {
    if (header.isNullOrBlank()) {
        return null
    }
    val ranges =
        try {
            Locale.LanguageRange.parse(header)
        } catch (exception: IllegalArgumentException) {
            return null
        }
    return ranges
        .map { it.range.substringBefore('-').lowercase() }
        .firstOrNull { it in EMAIL_LOCALES }
}
