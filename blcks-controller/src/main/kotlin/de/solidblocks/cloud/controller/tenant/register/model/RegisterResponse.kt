package de.solidblocks.cloud.controller.tenant.register.model

/**
 * [activationEmailSent] is false when the account was made but the email carrying the activation
 * link did not go out. The registration succeeded either way; the console uses it to offer the
 * resend at once instead of leaving a person waiting for an email that is not coming.
 */
data class RegisterResponse(
    val name: String,
    val email: String,
    val activationEmailSent: Boolean,
)
