package io.pelle.blcks.backend.model

import io.pelle.blcks.backend.error.ErrorMessage

data class ValidationErrorResponse(val errors: List<ErrorMessageResponse>)

fun ErrorMessage.toResponse() = ErrorMessageResponse(this.code, this.field, this.message)