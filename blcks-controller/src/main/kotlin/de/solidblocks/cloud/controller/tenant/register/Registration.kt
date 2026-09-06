package de.solidblocks.cloud.controller.tenant.register

/**
 * The outcome of a registration: the identity that now exists, and whether the email carrying the
 * activation link went out.
 *
 * The second is not an error. The account stands either way, and an activation email that was not
 * sent is asked for again (see [RegistrationService.resendActivationEmail]) rather than being a
 * reason to take the account away.
 */
data class Registration(
    val user: RegisteredUser,
    val activationEmailSent: Boolean,
)
