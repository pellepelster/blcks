package de.solidblocks.cloud.controller.utils

import com.fasterxml.jackson.databind.exc.MismatchedInputException
import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.deployment.DeploymentBusyException
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toResponse
import de.solidblocks.keycloak.TenantAlreadyExistsException
import de.solidblocks.keycloak.UserAlreadyExistsException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(ValidationErrorsException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleValidation(exception: ValidationErrorsException): ValidationErrorResponse =
        ValidationErrorResponse(exception.errors.map { it.toResponse() })

    /**
     * An entity a service resolved is not there, so the request is answered the way a controller
     * answers one whose path names an entity it cannot see.
     *
     * There is deliberately no handler for `IllegalArgumentException`: one used to map every
     * rejected argument to a 400 carrying its message, which turned a `require` guarding an
     * internal invariant into a client error and made an unknown entity a 400 here and a 404
     * everywhere else. Invalid input is reported as a [ValidationErrorsException] with a code, an
     * unknown entity as an [EntityNotFoundException], and what is left is a bug and answers 500.
     */
    @ExceptionHandler(EntityNotFoundException::class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    fun handleNotFound(exception: EntityNotFoundException) = Unit

    /**
     * The one response that carries a header of its own: `Retry-After` is how the limit is told to
     * a client that is not the console, and is seconds rather than a date because a relative wait
     * needs no agreement about the clock. It is never below one second - a `Retry-After: 0` reads
     * as "immediately", which is the one thing the caller must not do.
     */
    @ExceptionHandler(RateLimitedException::class)
    fun handleRateLimited(exception: RateLimitedException): ResponseEntity<ValidationErrorResponse> =
        ResponseEntity
            .status(HttpStatus.TOO_MANY_REQUESTS)
            .header(
                HttpHeaders.RETRY_AFTER,
                exception.retryAfter
                    .toSeconds()
                    .coerceAtLeast(1)
                    .toString(),
            ).body(
                ValidationErrorResponse(
                    listOf(ErrorMessage(ErrorCodes.RATE_LIMITED, "", RateLimitedException.MESSAGE).toResponse()),
                ),
            )

    // A conflict, not a bad request: the superseded deployment's run is still in flight and the
    // same call succeeds once it stopped.
    @ExceptionHandler(DeploymentBusyException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun handleDeploymentBusy(exception: DeploymentBusyException): ValidationErrorResponse =
        ValidationErrorResponse(
            listOf(
                ErrorMessage(ErrorCodes.DEPLOYMENT_BUSY, "", exception.message ?: "the previous deployment is still busy").toResponse(),
            ),
        )

    // Fallback for the check-then-create race: availability is validated up front,
    // but a concurrent registration can still win between the check and the create.
    @ExceptionHandler(UserAlreadyExistsException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleUserExists(exception: UserAlreadyExistsException): ValidationErrorResponse =
        ValidationErrorResponse(
            listOf(ErrorMessage(ErrorCodes.USER_EXISTS, "email", "a user with this email already exists").toResponse()),
        )

    @ExceptionHandler(TenantAlreadyExistsException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleTenantExists(exception: TenantAlreadyExistsException): ValidationErrorResponse =
        ValidationErrorResponse(
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "an organization with this name already exists").toResponse()),
        )

    // A required request field that is missing or null fails Jackson deserialization
    // before any service runs; surface it as the same kind of field validation error.
    @ExceptionHandler(HttpMessageNotReadableException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleUnreadableBody(exception: HttpMessageNotReadableException): ValidationErrorResponse {
        val field = (exception.cause as? MismatchedInputException)?.path?.lastOrNull()?.fieldName
        return ValidationErrorResponse(
            listOf(
                ErrorMessage(
                    ErrorCodes.MISSING_FIELD,
                    field ?: "body",
                    "${field ?: "request body"} is required",
                ).toResponse(),
            ),
        )
    }
}
