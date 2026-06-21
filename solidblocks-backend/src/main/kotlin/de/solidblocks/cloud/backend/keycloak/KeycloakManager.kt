package de.solidblocks.cloud.backend.keycloak

import de.solidblocks.cloud.backend.error.ErrorMessage
import jakarta.ws.rs.core.Response
import org.keycloak.admin.client.CreatedResponseUtil
import org.keycloak.admin.client.Keycloak
import org.keycloak.representations.idm.CredentialRepresentation
import org.keycloak.representations.idm.GroupRepresentation
import org.keycloak.representations.idm.UserRepresentation
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/** Manages users and groups in Keycloak via the admin API. */
@Service
class KeycloakManager(
    private val keycloak: Keycloak,
    private val properties: KeycloakProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Validates the email (the Keycloak login identity); returns the field errors, if any. */
    fun validateEmail(email: String): List<ErrorMessage> =
        buildList {
            if (email.isBlank()) {
                add(ErrorMessage("MISSING_EMAIL", "email", "email must not be blank"))
            } else if (!EMAIL_PATTERN.matches(email)) {
                add(ErrorMessage("INVALID_EMAIL", "email", "email must be a valid email address"))
            }
        }

    /** Checks that the email and the group (tenant) name are still free in Keycloak. */
    fun validateAvailability(
        name: String,
        email: String,
    ): List<ErrorMessage> =
        buildList {
            if (findUserId(email) != null) {
                add(ErrorMessage("USER_EXISTS", "email", "a user with this email already exists"))
            }
            if (findGroupId(name) != null) {
                add(ErrorMessage("NAME_TAKEN", "name", "an organization with this name already exists"))
            }
        }

    /**
     * Creates a disabled-credentials user: enabled but without a password and
     * with an unverified email. The user must complete [REQUIRED_ACTIONS] (set a
     * password, verify their email) via the link sent by [sendRegistrationEmail]
     * before they can log in.
     *
     * The login identity is the [email]; [name] is the display name.
     *
     * @return the created Keycloak user id (the `sub`).
     */
    fun createUser(
        name: String,
        email: String,
    ): String {
        val user =
            UserRepresentation().apply {
                this.username = email
                this.email = email
                this.firstName = name
                this.lastName = name
                isEnabled = true
                isEmailVerified = false
                requiredActions = REQUIRED_ACTIONS
            }

        keycloak.realm(properties.realm).users().create(user).use { response ->
            return when (response.status) {
                Response.Status.CONFLICT.statusCode -> throw UserAlreadyExistsException(email)
                Response.Status.CREATED.statusCode -> CreatedResponseUtil.getCreatedId(response)
                else -> throw IllegalStateException(
                    "Failed to create Keycloak user '$email', status ${response.status}",
                )
            }
        }
    }

    /**
     * Creates a ready-to-use user: enabled, email verified, with a permanent
     * password and no required actions, so it can log in immediately. Intended
     * for local test seeding. If the user already exists its id is returned
     * unchanged (idempotent).
     *
     * The login identity is the [email]; [name] is the display name.
     *
     * @return the Keycloak user id (the `sub`).
     */
    fun createActiveUser(
        name: String,
        email: String,
        password: String,
    ): String {
        val user =
            UserRepresentation().apply {
                this.username = email
                this.email = email
                this.firstName = name
                this.lastName = name
                isEnabled = true
                isEmailVerified = true
                requiredActions = emptyList()
                credentials =
                    listOf(
                        CredentialRepresentation().apply {
                            type = CredentialRepresentation.PASSWORD
                            value = password
                            isTemporary = false
                        },
                    )
            }

        keycloak.realm(properties.realm).users().create(user).use { response ->
            return when (response.status) {
                Response.Status.CREATED.statusCode -> CreatedResponseUtil.getCreatedId(response)
                Response.Status.CONFLICT.statusCode ->
                    findUserId(email)
                        ?: throw IllegalStateException("User '$email' exists but could not be looked up")
                else -> throw IllegalStateException(
                    "Failed to create Keycloak user '$email', status ${response.status}",
                )
            }
        }
    }

    /** Returns the id of the user with an exact [username] match, or null. */
    fun findUserId(username: String): String? =
        keycloak
            .realm(properties.realm)
            .users()
            .search(username, true)
            .firstOrNull()
            ?.id

    /**
     * Creates a top-level realm group named [name] (the tenant identity).
     *
     * @return the created group id.
     */
    fun createGroup(name: String): String {
        val group = GroupRepresentation().apply { this.name = name }

        keycloak.realm(properties.realm).groups().add(group).use { response ->
            return when (response.status) {
                Response.Status.CONFLICT.statusCode -> throw TenantAlreadyExistsException(name)
                Response.Status.CREATED.statusCode -> CreatedResponseUtil.getCreatedId(response)
                else -> throw IllegalStateException(
                    "Failed to create Keycloak group '$name', status ${response.status}",
                )
            }
        }
    }

    /** Returns the id of the top-level group with an exact [name] match, or null. */
    fun findGroupId(name: String): String? =
        keycloak
            .realm(properties.realm)
            .groups()
            .groups(name, 0, 1, false)
            .firstOrNull { it.name == name }
            ?.id

    /**
     * Best-effort removal of a freshly created [userId] and [groupId] to compensate a registration
     * that failed after the Keycloak objects were created. The DB side rolls back on failure, so
     * without this the user/group would be orphaned and the email/name stuck as "taken". Cleanup
     * errors are logged, not thrown, so the original failure still surfaces to the caller.
     */
    fun deleteUserAndGroup(
        userId: String,
        groupId: String?,
    ) {
        runCatching {
            keycloak
                .realm(properties.realm)
                .users()
                .delete(userId)
                .close()
        }.onFailure { log.warn("failed to clean up Keycloak user '{}' after a failed registration", userId, it) }
        if (groupId != null) {
            runCatching {
                keycloak
                    .realm(properties.realm)
                    .groups()
                    .group(groupId)
                    .remove()
            }.onFailure { log.warn("failed to clean up Keycloak group '{}' after a failed registration", groupId, it) }
        }
    }

    /** Adds the user [userId] to the group [groupId]. */
    fun addUserToGroup(
        userId: String,
        groupId: String,
    ) {
        keycloak
            .realm(properties.realm)
            .users()
            .get(userId)
            .joinGroup(groupId)
    }

    /**
     * Sends the registration email so the user can complete [REQUIRED_ACTIONS].
     * After completing them they are redirected to the app via the configured
     * client and redirect URI.
     */
    fun sendRegistrationEmail(userId: String) {
        keycloak.realm(properties.realm).users().get(userId).executeActionsEmail(
            properties.clientId,
            properties.appRedirectUri,
            REQUIRED_ACTIONS,
        )
    }

    companion object {
        private val REQUIRED_ACTIONS = listOf("UPDATE_PASSWORD", "VERIFY_EMAIL")
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
