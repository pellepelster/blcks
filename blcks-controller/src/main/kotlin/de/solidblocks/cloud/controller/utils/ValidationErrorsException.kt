package de.solidblocks.cloud.controller.utils

import de.solidblocks.base.ErrorMessage

class ValidationErrorsException(
    errors: List<ErrorMessage>,
) : RuntimeException("Request validation failed") {
    val errors: List<ErrorMessage> = errors.toList()
}

fun List<ErrorMessage>.throwIfInvalid() {
    if (isNotEmpty()) {
        throw ValidationErrorsException(this)
    }
}
