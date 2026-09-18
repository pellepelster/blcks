package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.base.BaseConstants
import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.base.entities.UserResourceId
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.keycloak.UserAlreadyExistsException
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Service
class RegistrationService(
    private val userService: UserService,
    private val keycloakManager: KeycloakManager,
    private val tenantProvisioner: TenantProvisioner,
    private val tenantService: TenantService,
) {
    private val log = KotlinLogging.logger {}

    /**
     * Public self-service registration: creates a Keycloak user without a password and mails them
     * the link to set one and verify their address. A [locale] is stored on the user, so Keycloak
     * writes that email and the later ones in that language.
     *
     * A registration whose email could not be sent still succeeds, and says so in
     * [Registration.activationEmailSent]. The account is complete by then, and removing it would
     * give up the name and the address although the email may well have gone out. The caller asks
     * for the email again through [resendActivationEmail] instead.
     *
     * The endpoint is public, so an email that has an account already gets the same answer as a
     * new one, and nothing is created. The email goes to that address instead
     * ([KeycloakManager.sendAccountExistsEmail]), so only its owner learns about the account. A
     * concurrent registration that takes the email between the check and the create gets the
     * same answer. A taken name is still refused: the name is in every host name of the tenant
     * and so is public.
     */
    fun register(
        name: String,
        email: String,
        locale: String? = null,
    ): Registration {
        validateFormat(name, email)
        validateNameAvailability(name)

        if (keycloakManager.findUserId(email) != null) {
            return alreadyRegistered(name, email)
        }

        val provisioned =
            try {
                provision(name, email) { keycloakManager.createUser(name, email, it + localeAttribute(locale)) }
            } catch (exception: UserAlreadyExistsException) {
                return alreadyRegistered(name, email)
            }

        val sent =
            sendWithRetries {
                keycloakManager.sendRegistrationEmail(provisioned.sub)
                true
            }
        return Registration(provisioned.user, activationEmailSent = sent)
    }

    /** The answer [register] gives a new registration, for an email that has an account already. */
    private fun alreadyRegistered(
        name: String,
        email: String,
    ) = Registration(
        RegisteredUser(name, email),
        activationEmailSent = sendWithRetries { keycloakManager.sendAccountExistsEmail(email) },
    )

    /**
     * Sends the activation email again to a user still waiting for it, and answers whether it went
     * out. Does nothing for an unregistered or already activated address, and answers the same
     * either way, so the endpoint says nothing about who has an account.
     */
    fun resendActivationEmail(email: String): Boolean {
        val sub = keycloakManager.findPendingActivation(email) ?: return false
        return sendWithRetries {
            keycloakManager.sendRegistrationEmail(sub)
            true
        }
    }

    /**
     * Asks Keycloak to send an email with [send], and answers whether it did. [send] answers false
     * when there is nobody to send to; that is not retried.
     *
     * Retried, because most failures here are momentary: a refused connection, a restarting
     * Keycloak. The attempts stop at [MAIL_SEND_BUDGET] rather than at a count, because a refusal
     * comes back in milliseconds and leaves room for another try, while a mail server that hangs
     * uses the whole budget on the first attempt.
     */
    private fun sendWithRetries(send: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + MAIL_SEND_BUDGET.inWholeNanoseconds
        var backoff = MAIL_SEND_BACKOFF

        repeat(MAIL_SEND_ATTEMPTS) { attempt ->
            try {
                return send()
            } catch (exception: Exception) {
                // Names neither the user nor the address: the subject of a user is as much an
                // identifier of a person as their address is. Which registration it was is read
                // from the activity log entry the provisioner wrote, by resource id.
                log.warn(exception) { "attempt ${attempt + 1} to send a registration email failed" }
            }

            if (attempt == MAIL_SEND_ATTEMPTS - 1 || System.nanoTime() + backoff.inWholeNanoseconds > deadline) {
                return false
            }
            if (!pause(backoff)) {
                return false
            }
            backoff *= 2
        }

        return false
    }

    /** Waits, and answers false when the wait was interrupted and the caller should stop. */
    private fun pause(duration: Duration): Boolean =
        try {
            Thread.sleep(duration.inWholeMilliseconds)
            true
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }

    /**
     * Admin-driven onboarding that skips the activation flow: creates a Keycloak user with
     * [password], email verified and no required actions, and provisions the tenant. No
     * registration email is sent, and the user can log in at once.
     */
    fun registerActive(
        name: String,
        email: String,
        password: String,
    ): RegisteredUser {
        validateFormat(name, email, validatePassword(password, email))
        (nameAvailability(name) + keycloakManager.validateEmailAvailability(email)).throwIfInvalid()

        return provision(name, email) { keycloakManager.createActiveUser(name, email, password, it) }.user
    }

    private fun validateFormat(
        name: String,
        email: String,
        extra: List<ErrorMessage> = emptyList(),
    ) = (userService.validate(name) + keycloakManager.validateEmail(email) + extra).throwIfInvalid()

    /** Only meaningful once the inputs are well-formed ([validateFormat]). */
    private fun nameAvailability(name: String) = keycloakManager.validateNameAvailability(name) + tenantService.validateAvailability(name)

    private fun validateNameAvailability(name: String) = nameAvailability(name).throwIfInvalid()

    /** A completed provisioning, carrying the keycloak subject the caller may still act on. */
    private data class Provisioned(
        val user: RegisteredUser,
        val sub: String,
    )

    /**
     * The registration flow both entry points share once they validated the input: create the
     * Keycloak user with [createUser], then the group, membership and database rows.
     *
     * Keycloak is not in the database transaction, so a failed provisioning removes the Keycloak
     * user and group by hand; otherwise the email and name stay taken. The compensation covers
     * every failure up to and including the commit.
     *
     * Nothing after the commit is compensated, and nothing after it may fail the registration: the
     * account works by then, and the activation email can be asked for again
     * ([resendActivationEmail]).
     */
    private fun provision(
        name: String,
        email: String,
        createUser: (attributes: Map<String, String>) -> String,
    ): Provisioned {
        // pre-generated so the keycloak objects carry them as metadata from the
        // start; the db rows created by the provisioner use the same ids
        val tenantResourceId = TenantResourceId(newResourceId())
        val userResourceId = UserResourceId(newResourceId())

        val sub = createUser(userAttributes(name, userResourceId))
        var groupId: String? = null
        try {
            groupId = keycloakManager.createGroup(name, tenantAttributes(name, tenantResourceId))
            keycloakManager.addUserToGroup(sub, groupId)
            tenantProvisioner.provision(name, sub, tenantResourceId, userResourceId)
        } catch (exception: Exception) {
            keycloakManager.deleteUserAndGroup(sub, groupId)
            throw exception
        }

        return Provisioned(RegisteredUser(name, email), sub)
    }

    private fun tenantAttributes(
        name: String,
        resourceId: TenantResourceId,
    ) = mapOf(
        BaseConstants.tenantNameLabel to name,
        BaseConstants.tenantResourceIdLabel to resourceId.id,
    )

    /**
     * The Keycloak user attribute that selects the language of the login pages and the emails of
     * the user, or nothing, which leaves Keycloak at its default language.
     */
    private fun localeAttribute(locale: String?): Map<String, String> =
        if (locale == null) emptyMap() else mapOf(KEYCLOAK_LOCALE_ATTRIBUTE to locale)

    private fun userAttributes(
        name: String,
        resourceId: UserResourceId,
    ) = mapOf(
        BaseConstants.userNameLabel to name,
        BaseConstants.userResourceIdLabel to resourceId.id,
    )

    /**
     * The realm password policy, checked before Keycloak is touched: Keycloak refuses a weaker
     * password on create too, but not as a validation error.
     */
    private fun validatePassword(
        password: String,
        email: String,
    ): List<ErrorMessage> =
        when {
            password.isBlank() ->
                listOf(ErrorMessage(ErrorCodes.MISSING_PASSWORD, "password", "password must not be blank"))
            password.length < MIN_PASSWORD_LENGTH ->
                listOf(
                    ErrorMessage(
                        ErrorCodes.INVALID_PASSWORD,
                        "password",
                        "password must have at least $MIN_PASSWORD_LENGTH characters",
                    ),
                )
            password.equals(email, ignoreCase = true) ->
                listOf(ErrorMessage(ErrorCodes.INVALID_PASSWORD, "password", "password must not be the email"))
            else -> emptyList()
        }

    companion object {
        /** Same as `length(12)` of the realm `password_policy` in `environments/modules/blcks-keycloak`. */
        const val MIN_PASSWORD_LENGTH = 12

        /** The Keycloak user attribute that holds the language of the user. */
        const val KEYCLOAK_LOCALE_ATTRIBUTE = "locale"

        private const val MAIL_SEND_ATTEMPTS = 3

        /** The wait before the second attempt; it doubles for the third. */
        private val MAIL_SEND_BACKOFF = 200.milliseconds

        /**
         * How much of the caller's request the retries may spend. The registration has already made
         * several Keycloak calls, so little is left for an email that is not arriving.
         */
        private val MAIL_SEND_BUDGET = 2.seconds
    }
}
