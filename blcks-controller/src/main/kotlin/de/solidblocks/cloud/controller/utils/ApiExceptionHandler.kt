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

    @ExceptionHandler(EntityNotFoundException::class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    fun handleNotFound(exception: EntityNotFoundException) = Unit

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
                    listOf(ErrorMessage(ErrorCodes.RATE_LIMITED, "", exception.message ?: RateLimitedException.MESSAGE).toResponse()),
                ),
            )

    @ExceptionHandler(DeploymentBusyException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun handleDeploymentBusy(exception: DeploymentBusyException): ValidationErrorResponse =
        ValidationErrorResponse(
            listOf(
                ErrorMessage(ErrorCodes.DEPLOYMENT_BUSY, "", exception.message ?: "the previous deployment is still busy").toResponse(),
            ),
        )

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
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "an account with this name already exists").toResponse()),
        )

    @ExceptionHandler(HttpMessageNotReadableException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleUnreadableBody(exception: HttpMessageNotReadableException): ValidationErrorResponse {
        val field = (exception.cause as? MismatchedInputException)?.path?.lastOrNull()?.fieldName
        return ValidationErrorResponse(
            listOf(
                ErrorMessage(
                    ErrorCodes.MISSING_FIELD,
                    field ?: "body",
                    if (field != null) "'$field' is required" else "the request body is required",
                ).toResponse(),
            ),
        )
    }
}
