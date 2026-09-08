package de.solidblocks.cloud.controller.utils

import de.solidblocks.base.ErrorMessage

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
