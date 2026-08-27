package de.solidblocks.cloud.backend.model

import de.solidblocks.base.ErrorMessage

data class ErrorMessageResponse(
    val code: String,
    val field: String,
    val message: String,
)

// The wire keeps a plain string: the code's name is the contract, and the response type stays a
// dumb dto rather than putting an internal enum in the generated client.
fun ErrorMessage.toResponse() = ErrorMessageResponse(this.code.name, this.field, this.message)
