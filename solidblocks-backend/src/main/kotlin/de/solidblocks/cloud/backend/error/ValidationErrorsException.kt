package de.solidblocks.cloud.backend.error

/**
 * Thrown when request validation fails. Carries the collected validation errors,
 * which [ApiExceptionHandler] renders as a JSON response.
 */
class ValidationErrorsException(
    errors: List<ErrorMessage>,
) : RuntimeException("Request validation failed") {
    val errors: List<ErrorMessage> = errors.toList()
}
