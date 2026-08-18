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

/**
 * Raises the collected errors as a [ValidationErrorsException], or does nothing when there are
 * none. The one way a service reports invalid input - anything else (a bare `require`, an
 * `IllegalArgumentException`) loses the per-field codes the console renders inline.
 */
fun List<ErrorMessage>.throwIfInvalid() {
    if (isNotEmpty()) {
        throw ValidationErrorsException(this)
    }
}
