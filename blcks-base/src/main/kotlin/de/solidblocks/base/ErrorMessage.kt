package de.solidblocks.base

/**
 * One thing wrong with a request, as the client is told it: a machine-readable [code] it can
 * branch on, the [field] it belongs to and a message to fall back on. The code is an
 * [ErrorCodes] rather than a string so the set stays enumerable and a typo cannot invent one;
 * it crosses the wire as the enum's name.
 */
data class ErrorMessage(
    val code: ErrorCodes,
    val field: String,
    val message: String,
)
