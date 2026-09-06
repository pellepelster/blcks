package de.solidblocks.keycloak

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.core.tenant.TenantDataManager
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
) : TenantDataManager {
    private val log = KotlinLogging.logger {}

    fun validateEmail(email: String): List<ErrorMessage> =
        buildList {
            if (email.isBlank()) {
                add(ErrorMessage(ErrorCodes.MISSING_EMAIL, "email", "email must not be blank"))
            } else if (!EMAIL_PATTERN.matches(email)) {
                add(ErrorMessage(ErrorCodes.INVALID_EMAIL, "email", "email must be a valid email address"))
            }
        }

    fun validateAvailability(
        name: String,
        email: String,
    ): List<ErrorMessage> =
        buildList {
            if (findUserId(email) != null) {
                add(ErrorMessage(ErrorCodes.USER_EXISTS, "email", "a user with this email already exists"))
            }
            if (findGroupId(name) != null) {
                add(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "an organization with this name already exists"))
            }
        }

    /**
     * The user is created without a password and with an unverified email: they must complete
     * [REQUIRED_ACTIONS] via the link sent by [sendRegistrationEmail] before they can log in.
     * The login identity is the [email]; [name] is only the display name.
     */
    fun createUser(
        name: String,
        email: String,
        attributes: Map<String, String> = emptyMap(),
    ): String =
        createdId("user '$email'") {
            keycloak.realm(properties.realm).users().create(
                userRepresentation(name, email, attributes).apply {
                    isEmailVerified = false
                    requiredActions = REQUIRED_ACTIONS
                },
            )
        } ?: throw UserAlreadyExistsException(email)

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
        createdId("user '$email'") {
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
            ?: throw IllegalStateException("User '$email' exists but could not be looked up")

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
     * The id Keycloak assigned to what [create] created, or null when it answered `409 Conflict`
     * - the one outcome both callers handle themselves, and differently. Any other non-created
     * status is an error nobody can act on, so it throws, naming [what] was being created.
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
     * when there is no such user or they have activated already. The login identity is the email,
     * so that is what a user is searched by.
     *
     * This is what makes a resent registration email safe to offer to anyone who asks for one: an
     * address that is not waiting for the link is never sent one, so the endpoint cannot be turned
     * into a way to mail a stranger, and a user who has finished the flow cannot be sent back into
     * it by somebody else.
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
     * Compensates a registration that failed after the Keycloak objects were created: the DB side
     * rolls back, so without this the email/name would stay stuck as "taken". Cleanup errors are
     * logged, not thrown, so the original failure still surfaces to the caller.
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
     * Idempotent, and failures are logged rather than thrown with every step still attempted, so a
     * partial outage removes what it can. Returns whether nothing of the group is left behind - the
     * wipe checks this before it deletes the database rows a retry would need.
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

    override val system = "keycloak"

    override fun deleteTenantData(resourceId: TenantResourceId) = true

    override fun deleteTenantData(name: TenantName) = deleteGroupWithMembers(name.name)

    companion object {
        private val REQUIRED_ACTIONS = listOf("UPDATE_PASSWORD", "VERIFY_EMAIL")
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        private const val MEMBER_PAGE_SIZE = 100
    }
}
