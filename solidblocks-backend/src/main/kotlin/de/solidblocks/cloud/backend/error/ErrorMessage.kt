package de.solidblocks.cloud.backend.error

data class ErrorMessage(
    val code: String,
    val field: String,
    val message: String,
)
