package de.solidblocks.cloud.controller.tenant.register.model

data class RegisterResponse(
    val name: String,
    val email: String,
    val activationEmailSent: Boolean,
)
