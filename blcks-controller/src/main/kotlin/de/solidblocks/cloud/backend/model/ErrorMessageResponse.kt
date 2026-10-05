package de.solidblocks.cloud.backend.model

import de.solidblocks.base.ErrorMessage

data class ErrorMessageResponse(
    val code: String,
    val field: String,
    val message: String,
)

fun ErrorMessage.toResponse() = ErrorMessageResponse(this.code.name, this.field, this.message)
