package de.solidblocks.cloud.backend.register

/** The validated identity produced by a successful registration. */
data class RegisteredUser(
    val name: String,
    val email: String,
)
