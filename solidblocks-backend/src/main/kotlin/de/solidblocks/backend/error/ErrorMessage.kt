package de.solidblocks.backend.error

data class ErrorMessage(
    val code: String,
    val field: String,
    val message: String,
)
