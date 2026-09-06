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
     * Public self-service registration: creates a Keycloak user without credentials and mails
     * them the link to set a password and verify their address before they can log in.
     *
     * A registration whose email could not be sent still succeeds, and says so in its
     * [Registration.activationEmailSent]. The account is complete by then, and the alternative -
     * reporting a failure and removing what was made - is worse in both directions: the name and
     * the address would have to be given up although the email may well have gone out (a mail
     * server that times out has usually accepted the message), and the caller would be told to
     * register again for an account that already works. What the caller does instead is ask for
     * the email again through [resendActivationEmail].
     */
    fun register(
        name: String,
        email: String,
    ): Registration =
        provision(name, email) { keycloakManager.createUser(name, email, it) }
            .let { Registration(it.user, activationEmailSent = sendActivationEmail(it.sub)) }

    /**
     * Sends the activation email again to a user who is still waiting for it, and answers whether
     * it went out. Does nothing for an address that is not registered, or whose user has activated
     * already - the caller is told the same either way, so the endpoint says nothing about who has
     * an account here.
     */
    fun resendActivationEmail(email: String): Boolean {
        val sub = keycloakManager.findPendingActivation(email) ?: return false
        return sendActivationEmail(sub)
    }

    /**
     * Asks Keycloak to send the activation email, and answers whether it did.
     *
     * Tried again because most of what fails here fails at once and for a moment only - a mail
     * server that refuses the connection, a Keycloak that is restarting. The attempts stop at
     * [MAIL_SEND_BUDGET] rather than at a count, because the failure that is worth waiting through
     * and the one that is not differ by how long they take: a refusal comes back in milliseconds
     * and leaves room for another try, while a mail server that hangs uses the whole budget on the
     * first attempt, and a person waiting for the page must not pay for a second one.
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
     * Admin-driven onboarding that skips the password-activation flow: creates a ready-to-use
     * Keycloak user with the given [password] (email verified, no required actions) and
     * provisions the tenant, without sending a registration email. The user can log in
     * immediately.
     */
    fun registerActive(
        name: String,
        email: String,
        password: String,
    ): RegisteredUser =
        provision(name, email, extraFormatValidation = validatePassword(password)) {
            keycloakManager.createActiveUser(name, email, password, it)
        }.user

    /** A completed provisioning, carrying the keycloak subject the caller may still act on. */
    private data class Provisioned(
        val user: RegisteredUser,
        val sub: String,
    )

    /**
     * The registration flow both entry points share: validate, create the Keycloak user via
     * [createUser] (which differs between them), then the group, membership and database rows.
     *
     * Keycloak is not part of the DB transaction, so if provisioning fails the already-created
     * Keycloak user/group must be removed by hand - otherwise they are orphaned and the
     * email/name stay permanently "taken". Compensation covers any failure up to (and including)
     * the DB commit.
     *
     * Nothing after the commit is compensated, and nothing after it may be allowed to fail the
     * registration: what is committed by then is a working account, and the caller's remaining
     * step - the activation email - is one that can be taken again later ([resendActivationEmail])
     * rather than one that is worth giving the identity up for.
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

    private fun validatePassword(password: String): List<ErrorMessage> =
        if (password.isBlank()) {
            listOf(ErrorMessage(ErrorCodes.MISSING_PASSWORD, "password", "password must not be blank"))
        } else {
            emptyList()
        }

    companion object {
        private const val MAIL_SEND_ATTEMPTS = 3

        /** The wait before the second attempt; it doubles for the third. */
        private val MAIL_SEND_BACKOFF = 200.milliseconds

        /**
         * How much of the caller's request the retries may spend. The registration itself has
         * already made several Keycloak calls by this point, so what is left over for an email
         * that is not arriving is small.
         */
        private val MAIL_SEND_BUDGET = 2.seconds
    }
}
