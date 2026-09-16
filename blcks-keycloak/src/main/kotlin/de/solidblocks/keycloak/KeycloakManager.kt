package de.solidblocks.keycloak

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.ws.rs.core.Response
import org.keycloak.admin.client.CreatedResponseUtil
import org.keycloak.admin.client.Keycloak
import org.keycloak.representations.idm.CredentialRepresentation
import org.keycloak.representations.idm.GroupRepresentation
import org.keycloak.representations.idm.UserRepresentation

class KeycloakManager(
    private val keycloak: Keycloak,
    private val properties: KeycloakProperties,
) : TenantDeletionStep {
    private val log = KotlinLogging.logger {}

    fun validateEmail(email: String): List<ErrorMessage> =
        buildList {
            if (email.isBlank()) {
                add(ErrorMessage(ErrorCodes.MISSING_EMAIL, "email", "email must not be blank"))
            } else if (!EMAIL_PATTERN.matches(email)) {
                add(ErrorMessage(ErrorCodes.INVALID_EMAIL, "email", "email must be a valid email address"))
            }
        }

    /**
     * Refuses a taken tenant name. The name is part of every host name of the tenant and so is
     * public, which is why an anonymous caller may learn that it is taken.
     */
    fun validateNameAvailability(name: String): List<ErrorMessage> =
        buildList {
            if (findGroupId(name) != null) {
                add(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "an account with this name already exists"))
            }
        }

    /**
     * Refuses a taken email. Only for authenticated callers: an anonymous caller must not learn
     * which addresses have an account (see `RegistrationService.register`).
     */
    fun validateEmailAvailability(email: String): List<ErrorMessage> =
        buildList {
            if (findUserId(email) != null) {
                add(ErrorMessage(ErrorCodes.USER_EXISTS, "email", "a user with this email already exists"))
            }
        }

    /**
     * The user is created without a password and with an unverified email, so they complete
     * [REQUIRED_ACTIONS] through the link [sendRegistrationEmail] sends before they can log in.
     * The login identity is [email]; [name] is the display name.
     */
    fun createUser(
        name: String,
        email: String,
        attributes: Map<String, String> = emptyMap(),
    ): String =
        createdId("user") {
            keycloak.realm(properties.realm).users().create(
                userRepresentation(name, email, attributes).apply {
                    isEmailVerified = false
                    requiredActions = REQUIRED_ACTIONS
                },
            )
        } ?: throw UserAlreadyExistsException()

    /**
     * Creates a user that can log in immediately - email verified, permanent password, no required
     * actions - for local test seeding. Idempotent: an existing user is returned unchanged.
     */
    fun createActiveUser(
        name: String,
        email: String,
        password: String,
        attributes: Map<String, String> = emptyMap(),
    ): String =
        createdId("user") {
            keycloak.realm(properties.realm).users().create(
                userRepresentation(name, email, attributes).apply {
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
                },
            )
        } ?: findUserId(email)
            ?: throw IllegalStateException("Keycloak user exists but could not be looked up")

    /** The common shape of a realm user; the caller sets what differs between the two flows. */
    private fun userRepresentation(
        name: String,
        email: String,
        attributes: Map<String, String>,
    ) = UserRepresentation().apply {
        this.username = email
        this.email = email
        this.firstName = name
        this.lastName = name
        isEnabled = true
        this.attributes = attributes.mapValues { listOf(it.value) }
    }

    /**
     * The id Keycloak assigned to what [create] created, or null on `409 Conflict`, which both
     * callers handle themselves. Any other non-created status throws, naming [what]. The message
     * reaches the log, so [what] names the operation and never PII such as the email.
     */
    private fun createdId(
        what: String,
        create: () -> Response,
    ): String? =
        create().use { response ->
            when (response.status) {
                Response.Status.CREATED.statusCode -> CreatedResponseUtil.getCreatedId(response)
                Response.Status.CONFLICT.statusCode -> null
                else -> throw IllegalStateException("Failed to create Keycloak $what, status ${response.status}")
            }
        }

    fun findUserId(username: String): String? =
        keycloak
            .realm(properties.realm)
            .users()
            .search(username, true)
            .firstOrNull()
            ?.id

    /**
     * The subject of the user registered under [email] while they still have to activate, and null
     * when there is no such user or they have activated. The email is the login identity.
     *
     * This makes a resent registration email safe to offer to anyone: an address that is not
     * waiting for the link is never sent one, so the endpoint cannot mail a stranger.
     */
    fun findPendingActivation(email: String): String? =
        keycloak
            .realm(properties.realm)
            .users()
            .search(email, true)
            .firstOrNull()
            ?.takeIf { it.isEmailVerified != true || !it.requiredActions.isNullOrEmpty() }
            ?.id

    fun createGroup(
        name: String,
        attributes: Map<String, String> = emptyMap(),
    ): String =
        createdId("group '$name'") {
            keycloak.realm(properties.realm).groups().add(
                GroupRepresentation().apply {
                    this.name = name
                    this.attributes = attributes.mapValues { listOf(it.value) }
                },
            )
        } ?: throw TenantAlreadyExistsException(name)

    fun findGroupId(name: String): String? =
        keycloak
            .realm(properties.realm)
            .groups()
            .groups(name, 0, 1, false)
            .firstOrNull { it.name == name }
            ?.id

    /**
     * Compensates a registration that failed after the Keycloak objects were created. The database
     * side rolls back, so without this the email and name would stay taken. Cleanup errors are
     * logged, not thrown, so the original failure still reaches the caller.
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
        }.onFailure { log.warn(it) { "failed to clean up Keycloak user '$userId' after a failed registration" } }
        if (groupId != null) {
            runCatching {
                keycloak
                    .realm(properties.realm)
                    .groups()
                    .group(groupId)
                    .remove()
            }.onFailure { log.warn(it) { "failed to clean up Keycloak group '$groupId' after a failed registration" } }
        }
    }

    /**
     * Idempotent. Failures are logged rather than thrown and every step is attempted, so a partial
     * outage removes what it can. Returns whether nothing of the group is left behind, which the
     * wipe checks before it deletes the rows a retry would need.
     */
    fun deleteGroupWithMembers(name: String): Boolean {
        val groupId = findGroupId(name)
        if (groupId == null) {
            log.info { "no Keycloak group '$name' to delete" }
            return true
        }

        var complete = true
        val group = keycloak.realm(properties.realm).groups().group(groupId)
        val members =
            runCatching {
                generateSequence(0) { it + MEMBER_PAGE_SIZE }
                    .map { offset -> group.members(offset, MEMBER_PAGE_SIZE) }
                    .takeWhile { it.isNotEmpty() }
                    .flatten()
                    .toList()
            }.getOrElse {
                // members that cannot even be listed cannot be reported as deleted
                log.warn(it) { "failed to list members of Keycloak group '$name'" }
                complete = false
                emptyList()
            }

        members.forEach { member ->
            runCatching {
                keycloak
                    .realm(properties.realm)
                    .users()
                    .delete(member.id)
                    .close()
            }.onFailure {
                log.warn(it) { "failed to delete Keycloak user '${member.id}' of group '$name'" }
                complete = false
            }
        }

        runCatching { group.remove() }
            .onFailure {
                log.warn(it) { "failed to delete Keycloak group '$name'" }
                complete = false
            }

        return complete
    }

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

    /** After completing [REQUIRED_ACTIONS] the user is redirected to the app via the configured client. */
    fun sendRegistrationEmail(userId: String) {
        keycloak.realm(properties.realm).users().get(userId).executeActionsEmail(
            properties.clientId,
            properties.appRedirectUri,
            REQUIRED_ACTIONS,
        )
    }

    /**
     * Tells the user registered under [email] that a registration for their address came in, and
     * answers false when there is no such user.
     *
     * A user still waiting to activate gets the activation email again. An activated user gets a
     * link that only sets a new password; the email theme tells from the missing `VERIFY_EMAIL`
     * that the account exists already. This link is what the public reset of a password on the
     * login page sends too, so it gives a caller nothing new.
     */
    fun sendAccountExistsEmail(email: String): Boolean {
        val user =
            keycloak
                .realm(properties.realm)
                .users()
                .search(email, true)
                .firstOrNull() ?: return false

        if (user.isEmailVerified != true || !user.requiredActions.isNullOrEmpty()) {
            sendRegistrationEmail(user.id)
        } else {
            keycloak.realm(properties.realm).users().get(user.id).executeActionsEmail(
                properties.clientId,
                properties.appRedirectUri,
                ACCOUNT_EXISTS_ACTIONS,
            )
        }
        return true
    }

    override val what = "keycloak"

    override val stage = TenantDeletionStages.KEYCLOAK

    /**
     * Removes the tenant's group and its members. Answers 1 when there was a group to remove, so a
     * run that found none reports nothing to do; [isDeleted] is what says the step is through.
     */
    override fun requestDeletion(tenant: TenantDeletionTarget): Int {
        if (findGroupId(tenant.name.name) == null) {
            return 0
        }

        deleteGroupWithMembers(tenant.name.name)
        return 1
    }

    /** Whether no group of the tenant is left, members included: the group goes last. */
    override fun isDeleted(tenant: TenantDeletionTarget) = findGroupId(tenant.name.name) == null

    companion object {
        private val REQUIRED_ACTIONS = listOf("UPDATE_PASSWORD", "VERIFY_EMAIL")

        /** Without `VERIFY_EMAIL`, which is how the email theme tells this email from the activation. */
        private val ACCOUNT_EXISTS_ACTIONS = listOf("UPDATE_PASSWORD")
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        private const val MEMBER_PAGE_SIZE = 100
    }
}
