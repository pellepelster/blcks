package de.solidblocks.backend.register

import de.solidblocks.backend.error.ErrorMessage
import de.solidblocks.backend.error.ValidationErrorsException
import de.solidblocks.backend.keycloak.KeycloakUserService
import de.solidblocks.backend.keycloak.UserAlreadyExistsException
import de.solidblocks.backend.model.ValidationErrorResponse
import de.solidblocks.backend.register.model.RegisterRequest
import de.solidblocks.backend.register.model.RegisterResponse
import de.solidblocks.model.UserRepository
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
    private val keycloakUserService: KeycloakUserService,
    private val userRepository: UserRepository,
) {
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
        val errors = mutableListOf<ErrorMessage>()

        val name = request.name
        if (name.isNullOrBlank()) {
            errors.add(ErrorMessage("MISSING_NAME", "name", "name must not be blank"))
        }

        val email = request.email
        if (email.isNullOrBlank()) {
            errors.add(ErrorMessage("MISSING_EMAIL", "email", "email must not be blank"))
        } else if (!EMAIL_PATTERN.matches(email)) {
            errors.add(ErrorMessage("INVALID_EMAIL", "email", "email must be a valid email address"))
        }

        if (errors.isNotEmpty()) {
            throw ValidationErrorsException(errors)
        }

        val sub =
            try {
                keycloakUserService.createUser(name!!, email!!)
            } catch (exception: UserAlreadyExistsException) {
                throw ValidationErrorsException(
                    listOf(ErrorMessage("USER_EXISTS", "name", "a user with this name already exists")),
                )
            }

        userRepository.addUser(name!!, sub)
        keycloakUserService.sendRegistrationEmail(sub)

        return RegisterResponse(name, email!!)
    }

    companion object {
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
