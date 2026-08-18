package de.solidblocks.cloud.backend.register

import de.solidblocks.base.BaseConstants
import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.entities.UserResourceId
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.keycloak.KeycloakManager
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class RegistrationService(
    private val userService: UserService,
    private val keycloakManager: KeycloakManager,
    private val tenantProvisioner: TenantProvisioner,
    private val tenantsService: TenantsService,
) {
    fun register(
        name: String,
        email: String,
    ): RegisteredUser {
        val formatErrors = userService.validate(name) + keycloakManager.validateEmail(email)
        if (formatErrors.isNotEmpty()) {
            throw ValidationErrorsException(formatErrors)
        }

        // Phase 2: uniqueness, only meaningful once the inputs are well-formed.
        val availabilityErrors = keycloakManager.validateAvailability(name, email) + tenantsService.validateAvailability(name)
        if (availabilityErrors.isNotEmpty()) {
            throw ValidationErrorsException(availabilityErrors)
        }

        // Keycloak is not part of the DB transaction, so if provisioning fails the already-created
        // Keycloak user/group must be removed by hand - otherwise they are orphaned and the
        // email/name stay permanently "taken". Compensate on any failure up to (and including) the
        // DB commit; the email is sent afterwards, where a send failure no longer orphans anything.
        // pre-generated so the keycloak objects carry them as metadata from the
        // start; the db rows created by the provisioner use the same ids
        val tenantResourceId = TenantResourceId(newResourceId())
        val userResourceId = UserResourceId(newResourceId())

        val sub = keycloakManager.createUser(name, email, userAttributes(name, userResourceId))
        var groupId: String? = null
        try {
            groupId = keycloakManager.createGroup(name, tenantAttributes(name, tenantResourceId))
            keycloakManager.addUserToGroup(sub, groupId)
            tenantProvisioner.provision(name, sub, tenantResourceId, userResourceId)
        } catch (exception: Exception) {
            keycloakManager.deleteUserAndGroup(sub, groupId)
            throw exception
        }

        keycloakManager.sendRegistrationEmail(sub)

        return RegisteredUser(name, email)
    }

    /**
     * Admin-driven onboarding that skips the password-activation flow: creates a
     * ready-to-use Keycloak user with the given [password] (email verified, no
     * required actions) and provisions the tenant, without sending a registration
     * email. The user can log in immediately.
     */
    fun registerActive(
        name: String,
        email: String,
        password: String,
    ): RegisteredUser {
        val formatErrors =
            userService.validate(name) +
                keycloakManager.validateEmail(email) +
                validatePassword(password)
        if (formatErrors.isNotEmpty()) {
            throw ValidationErrorsException(formatErrors)
        }

        val availabilityErrors = keycloakManager.validateAvailability(name, email) + tenantsService.validateAvailability(name)
        if (availabilityErrors.isNotEmpty()) {
            throw ValidationErrorsException(availabilityErrors)
        }

        val tenantResourceId = TenantResourceId(newResourceId())
        val userResourceId = UserResourceId(newResourceId())

        val sub = keycloakManager.createActiveUser(name, email, password, userAttributes(name, userResourceId))
        var groupId: String? = null
        try {
            groupId = keycloakManager.createGroup(name, tenantAttributes(name, tenantResourceId))
            keycloakManager.addUserToGroup(sub, groupId)
            tenantProvisioner.provision(name, sub, tenantResourceId, userResourceId)
        } catch (exception: Exception) {
            keycloakManager.deleteUserAndGroup(sub, groupId)
            throw exception
        }

        return RegisteredUser(name, email)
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
            listOf(ErrorMessage("MISSING_PASSWORD", "password", "password must not be blank"))
        } else {
            emptyList()
        }
}

@Component
class TenantProvisioner(
    private val userService: UserService,
    private val tenantsService: TenantsService,
) {
    @Transactional
    fun provision(
        name: String,
        sub: String,
        tenantResourceId: TenantResourceId = TenantResourceId(newResourceId()),
        userResourceId: UserResourceId = UserResourceId(newResourceId()),
    ) {
        val tenant = tenantsService.create(name, adminPermissions(), tenantResourceId)
        userService.addUser(name, sub, tenant.id, userResourceId)
    }
}
