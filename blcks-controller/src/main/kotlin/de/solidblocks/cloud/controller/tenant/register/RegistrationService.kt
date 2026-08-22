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
import org.springframework.stereotype.Service

@Service
class RegistrationService(
    private val userService: UserService,
    private val keycloakManager: KeycloakManager,
    private val tenantProvisioner: TenantProvisioner,
    private val tenantService: TenantService,
) {
    /**
     * Public self-service registration: creates a Keycloak user without credentials and mails
     * them the link to set a password and verify their address before they can log in.
     */
    fun register(
        name: String,
        email: String,
    ): RegisteredUser =
        provision(name, email) { keycloakManager.createUser(name, email, it) }
            .also { keycloakManager.sendRegistrationEmail(it.sub) }
            .user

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
     * the DB commit; anything a caller does afterwards no longer orphans anything.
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
}
