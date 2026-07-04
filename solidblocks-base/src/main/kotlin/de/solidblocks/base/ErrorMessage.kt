package de.solidblocks.base

data class ErrorMessage(
    val code: String,
    val field: String,
    val message: String,
)

fun List<ErrorMessage>.throwIfHasErrors() {
    if (this.isNotEmpty()) {
        throw IllegalArgumentException("expected no errors but got ${this.joinToString(", ") { "${it.field}: ${it.message}" }}")
    }
}
