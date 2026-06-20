package de.solidblocks.cloud.backend.model

data class ErrorMessageResponse(
    val code: String,
    val field: String,
    val message: String,
)
