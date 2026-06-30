package de.solidblocks.cloud.backend.register

import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.error.ErrorMessage
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.keycloak.KeycloakManager
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService.Companion.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Onboards a new user: creates the Keycloak user (logging in by email) and a
 * Keycloak group named after the registration name (the tenant identity), then
 * provisions the matching tenant and a default environment, and finally sends the
 * registration email.
 */
@Service
class RegistrationService(
    private val userService: UserService,
    private val keycloakManager: KeycloakManager,
    private val tenantProvisioner: TenantProvisioner,
) {
    fun register(
        name: String,
        email: String,
    ): RegisteredUser {
        // Phase 1: presence/format, aggregated across both fields so the client
        // sees every problem at once.
        val formatErrors = userService.validateName(name) + keycloakManager.validateEmail(email)
        if (formatErrors.isNotEmpty()) {
            throw ValidationErrorsException(formatErrors)
        }

        // Phase 2: uniqueness, only meaningful once the inputs are well-formed.
        val availabilityErrors = keycloakManager.validateAvailability(name, email)
        if (availabilityErrors.isNotEmpty()) {
            throw ValidationErrorsException(availabilityErrors)
        }

        // Keycloak is not part of the DB transaction, so if provisioning fails the already-created
        // Keycloak user/group must be removed by hand — otherwise they are orphaned and the
        // email/name stay permanently "taken". Compensate on any failure up to (and including) the
        // DB commit; the email is sent afterwards, where a send failure no longer orphans anything.
        val sub = keycloakManager.createUser(name, email)
        var groupId: String? = null
        try {
            groupId = keycloakManager.createGroup(name)
            keycloakManager.addUserToGroup(sub, groupId)
            tenantProvisioner.provision(name, sub)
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
            userService.validateName(name) +
                keycloakManager.validateEmail(email) +
                validatePassword(password)
        if (formatErrors.isNotEmpty()) {
            throw ValidationErrorsException(formatErrors)
        }

        val availabilityErrors = keycloakManager.validateAvailability(name, email)
        if (availabilityErrors.isNotEmpty()) {
            throw ValidationErrorsException(availabilityErrors)
        }

        val sub = keycloakManager.createActiveUser(name, email, password)
        var groupId: String? = null
        try {
            groupId = keycloakManager.createGroup(name)
            keycloakManager.addUserToGroup(sub, groupId)
            tenantProvisioner.provision(name, sub)
        } catch (exception: Exception) {
            keycloakManager.deleteUserAndGroup(sub, groupId)
            throw exception
        }

        return RegisteredUser(name, email)
    }

    private fun validatePassword(password: String): List<ErrorMessage> =
        if (password.isBlank()) {
            listOf(ErrorMessage("MISSING_PASSWORD", "password", "password must not be blank"))
        } else {
            emptyList()
        }
}

/** Atomically persists the user, tenant and the tenant's default resource group and environment. */
@Component
class TenantProvisioner(
    private val userService: UserService,
    private val tenantsService: TenantsService,
    private val resourceGroupService: ResourceGroupService,
    private val environmentService: EnvironmentService,
) {
    @Transactional
    fun provision(
        name: String,
        sub: String,
    ) {
        // the user links to its tenant, so the tenant must exist first
        val tenant = tenantsService.create(name, adminPermissions())
        userService.addUser(name, sub, tenant.id)
        resourceGroupService.create(tenant.id, DEFAULT_RESOURCE_GROUP_NAME, adminPermissions())
        environmentService.create(
            tenant = tenant.id,
            name = DEFAULT_ENVIRONMENT_NAME,
            sshPrivateKey = PLACEHOLDER_SSH_KEY,
            sshPublicKey = PLACEHOLDER_SSH_KEY,
            publicDefault = true,
            permissions = adminPermissions(),
        )
    }

    companion object {
        const val DEFAULT_ENVIRONMENT_NAME = "default"
        private const val PLACEHOLDER_SSH_KEY = "placeholder"
    }
}
