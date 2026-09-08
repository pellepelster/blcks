package de.solidblocks.cloud.controller.tenant.register

/**
 * The outcome of a registration: the identity that now exists, and whether the activation email
 * went out. The second is not an error: the account stands either way, and the email is asked for
 * again (see [RegistrationService.resendActivationEmail]).
 */
data class Registration(
    val user: RegisteredUser,
    val activationEmailSent: Boolean,
)
