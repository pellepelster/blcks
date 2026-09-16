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
     * the link to set one and verify their address.
     *
     * A registration whose email could not be sent still succeeds, and says so in
     * [Registration.activationEmailSent]. The account is complete by then, and removing it would
     * give up the name and the address although the email may well have gone out. The caller asks
     * for the email again through [resendActivationEmail] instead.
     */
    fun register(
        name: String,
        email: String,
    ): Registration =
        provision(name, email) { keycloakManager.createUser(name, email, it) }
            .let { Registration(it.user, activationEmailSent = sendActivationEmail(it.sub)) }

    /**
     * Sends the activation email again to a user still waiting for it, and answers whether it went
     * out. Does nothing for an unregistered or already activated address, and answers the same
     * either way, so the endpoint says nothing about who has an account.
     */
    fun resendActivationEmail(email: String): Boolean {
        val sub = keycloakManager.findPendingActivation(email) ?: return false
        return sendActivationEmail(sub)
    }

    /**
     * Asks Keycloak to send the activation email, and answers whether it did.
     *
     * Retried, because most failures here are momentary: a refused connection, a restarting
     * Keycloak. The attempts stop at [MAIL_SEND_BUDGET] rather than at a count, because a refusal
     * comes back in milliseconds and leaves room for another try, while a mail server that hangs
     * uses the whole budget on the first attempt.
     */
    private fun sendActivationEmail(sub: String): Boolean {
        val deadline = System.nanoTime() + MAIL_SEND_BUDGET.inWholeNanoseconds
        var backoff = MAIL_SEND_BACKOFF

        repeat(MAIL_SEND_ATTEMPTS) { attempt ->
            try {
                keycloakManager.sendRegistrationEmail(sub)
                return true
            } catch (exception: Exception) {
                // Names neither the user nor the address: the subject of a user is as much an
                // identifier of a person as their address is. Which registration it was is read
                // from the activity log entry the provisioner wrote, by resource id.
                log.warn(exception) { "attempt ${attempt + 1} to send an activation email failed" }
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
    ): RegisteredUser =
        provision(name, email, extraFormatValidation = validatePassword(password, email)) {
            keycloakManager.createActiveUser(name, email, password, it)
        }.user

    /** A completed provisioning, carrying the keycloak subject the caller may still act on. */
    private data class Provisioned(
        val user: RegisteredUser,
        val sub: String,
    )

    /**
     * The registration flow both entry points share: validate, create the Keycloak user with
     * [createUser], then the group, membership and database rows.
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
        extraFormatValidation: List<ErrorMessage> = emptyList(),
        createUser: (attributes: Map<String, String>) -> String,
    ): Provisioned {
        (userService.validate(name) + keycloakManager.validateEmail(email) + extraFormatValidation).throwIfInvalid()

        // Phase 2: uniqueness, only meaningful once the inputs are well-formed.
        (keycloakManager.validateAvailability(name, email) + tenantService.validateAvailability(name)).throwIfInvalid()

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
