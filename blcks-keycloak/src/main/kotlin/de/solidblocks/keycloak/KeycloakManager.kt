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

    fun validateNameAvailability(name: String): List<ErrorMessage> =
        buildList {
            if (findGroupId(name) != null) {
                add(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "an account with this name already exists"))
            }
        }

    fun validateEmailAvailability(email: String): List<ErrorMessage> =
        buildList {
            if (findUserId(email) != null) {
                add(ErrorMessage(ErrorCodes.USER_EXISTS, "email", "a user with this email already exists"))
            }
        }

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

    fun sendRegistrationEmail(userId: String) {
        keycloak.realm(properties.realm).users().get(userId).executeActionsEmail(
            properties.clientId,
            properties.appRedirectUri,
            REQUIRED_ACTIONS,
        )
    }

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

    override fun requestDeletion(tenant: TenantDeletionTarget): Int {
        if (findGroupId(tenant.name.name) == null) {
            return 0
        }

        deleteGroupWithMembers(tenant.name.name)
        return 1
    }

    override fun isDeleted(tenant: TenantDeletionTarget) = findGroupId(tenant.name.name) == null

    companion object {
        private val REQUIRED_ACTIONS = listOf("UPDATE_PASSWORD", "VERIFY_EMAIL")

        private val ACCOUNT_EXISTS_ACTIONS = listOf("UPDATE_PASSWORD")
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        private const val MEMBER_PAGE_SIZE = 100
    }
}
