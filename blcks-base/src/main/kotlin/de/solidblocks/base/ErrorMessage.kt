package de.solidblocks.base

data class ErrorMessage(
    val code: ErrorCodes,
    val field: String,
    val message: String,
)
