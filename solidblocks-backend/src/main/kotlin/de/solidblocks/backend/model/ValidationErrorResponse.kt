package de.solidblocks.backend.model

import de.solidblocks.backend.error.ErrorMessage

data class ValidationErrorResponse(
    val errors: List<ErrorMessageResponse>,
)

fun ErrorMessage.toResponse() = ErrorMessageResponse(this.code, this.field, this.message)
