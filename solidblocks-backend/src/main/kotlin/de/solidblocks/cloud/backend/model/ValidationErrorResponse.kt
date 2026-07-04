package de.solidblocks.cloud.backend.model

import de.solidblocks.base.ErrorMessage

data class ValidationErrorResponse(
    val errors: List<ErrorMessageResponse>,
)

fun ErrorMessage.toResponse() = ErrorMessageResponse(this.code, this.field, this.message)
