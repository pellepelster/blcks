package de.solidblocks.backend.model

data class ErrorMessageResponse(
    val code: String,
    val field: String,
    val message: String,
)
