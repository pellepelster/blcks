package de.solidblocks.cloud.backend.error

import de.solidblocks.base.ErrorMessage

/**
 * Thrown when request validation fails. Carries the collected validation errors,
 * which [ApiExceptionHandler] renders as a JSON response.
 */
class ValidationErrorsException(
    errors: List<ErrorMessage>,
) : RuntimeException("Request validation failed") {
    val errors: List<ErrorMessage> = errors.toList()
}
