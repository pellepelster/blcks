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

    private fun alreadyRegistered(
        name: String,
        email: String,
    ) = Registration(
        RegisteredUser(name, email),
        activationEmailSent = sendWithRetries { keycloakManager.sendAccountExistsEmail(email) },
    )

    fun resendActivationEmail(email: String): Boolean {
        val sub = keycloakManager.findPendingActivation(email) ?: return false
        return sendWithRetries {
            keycloakManager.sendRegistrationEmail(sub)
            true
        }
    }

    private fun sendWithRetries(send: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + MAIL_SEND_BUDGET.inWholeNanoseconds
        var backoff = MAIL_SEND_BACKOFF

        repeat(MAIL_SEND_ATTEMPTS) { attempt ->
            try {
                return send()
            } catch (exception: Exception) {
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

    private fun pause(duration: Duration): Boolean =
        try {
            Thread.sleep(duration.inWholeMilliseconds)
            true
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }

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

    private fun nameAvailability(name: String) = keycloakManager.validateNameAvailability(name) + tenantService.validateAvailability(name)

    private fun validateNameAvailability(name: String) = nameAvailability(name).throwIfInvalid()

    private data class Provisioned(
        val user: RegisteredUser,
        val sub: String,
    )

    private fun provision(
        name: String,
        email: String,
        createUser: (attributes: Map<String, String>) -> String,
    ): Provisioned {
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

    private fun localeAttribute(locale: String?): Map<String, String> =
        if (locale == null) emptyMap() else mapOf(KEYCLOAK_LOCALE_ATTRIBUTE to locale)

    private fun userAttributes(
        name: String,
        resourceId: UserResourceId,
    ) = mapOf(
        BaseConstants.userNameLabel to name,
        BaseConstants.userResourceIdLabel to resourceId.id,
    )

    private fun validatePassword(
        password: String,
        email: String,
    ): List<ErrorMessage> =
        when {
            password.isBlank() ->
                listOf(ErrorMessage(ErrorCodes.MISSING_PASSWORD, "password", "'password' is required"))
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
        const val MIN_PASSWORD_LENGTH = 12

        const val KEYCLOAK_LOCALE_ATTRIBUTE = "locale"

        private const val MAIL_SEND_ATTEMPTS = 3

        private val MAIL_SEND_BACKOFF = 200.milliseconds

        private val MAIL_SEND_BUDGET = 2.seconds
    }
}
