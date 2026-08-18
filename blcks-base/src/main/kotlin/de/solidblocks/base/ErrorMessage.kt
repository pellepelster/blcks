package de.solidblocks.base

data class ErrorMessage(
    val code: String,
    val field: String,
    val message: String,
)
