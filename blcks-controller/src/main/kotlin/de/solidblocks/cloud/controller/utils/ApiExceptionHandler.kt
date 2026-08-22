package de.solidblocks.cloud.controller.utils

import com.fasterxml.jackson.databind.exc.MismatchedInputException
import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.deployment.DeploymentBusyException
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toResponse
import de.solidblocks.keycloak.TenantAlreadyExistsException
import de.solidblocks.keycloak.UserAlreadyExistsException
import org.springframework.http.HttpStatus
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
     * A rejected argument is a bad request, wherever it was raised - a service guard
     * ("unknown server type '…'"), or a `require` in the model. Handled centrally so
     * every endpoint answers the same way; without it each controller had to wrap its
     * service calls to avoid a 500, and the ones that did not returned one.
     *
     * The message is not attributable to a request field, so it is reported unbound
     * (empty `field`), the same shape [ValidationErrorsException] produces.
     */
    @ExceptionHandler(IllegalArgumentException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleIllegalArgument(exception: IllegalArgumentException): ValidationErrorResponse =
        ValidationErrorResponse(
            listOf(
                ErrorMessage(ErrorCodes.INVALID_REQUEST, "", exception.message ?: "invalid request").toResponse(),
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
