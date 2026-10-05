package de.solidblocks.cloud.controller.tenant.register

data class Registration(
    val user: RegisteredUser,
    val activationEmailSent: Boolean,
)
