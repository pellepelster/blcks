package de.solidblocks.cloud.backend.error

import de.solidblocks.base.ErrorMessage

class ValidationErrorsException(
    errors: List<ErrorMessage>,
) : RuntimeException("Request validation failed") {
    val errors: List<ErrorMessage> = errors.toList()
}
