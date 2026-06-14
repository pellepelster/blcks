package io.pelle.blcks.backend.keycloak

import jakarta.ws.rs.core.Response
import org.keycloak.admin.client.CreatedResponseUtil
import org.keycloak.admin.client.Keycloak
import org.keycloak.representations.idm.UserRepresentation
import org.springframework.stereotype.Service

/** Creates users in Keycloak via the admin API. */
@Service
class KeycloakUserService(
	private val keycloak: Keycloak,
	private val properties: KeycloakProperties,
) {

	/**
	 * Creates a disabled-credentials user: enabled but without a password and
	 * with an unverified email. The user must complete [REQUIRED_ACTIONS] (set a
	 * password, verify their email) via the link sent by [sendRegistrationEmail]
	 * before they can log in.
	 *
	 * @return the created Keycloak user id (the `sub`).
	 */
	fun createUser(username: String, email: String): String {
		val user = UserRepresentation().apply {
			this.username = username
			this.email = email
			// A complete profile so the "Verify Profile" action does not block login.
			this.firstName = username
			this.lastName = username
			isEnabled = true
			isEmailVerified = false
			requiredActions = REQUIRED_ACTIONS
		}

		keycloak.realm(properties.realm).users().create(user).use { response ->
			return when (response.status) {
				Response.Status.CONFLICT.statusCode -> throw UserAlreadyExistsException(username)
				Response.Status.CREATED.statusCode -> CreatedResponseUtil.getCreatedId(response)
				else -> throw IllegalStateException(
					"Failed to create Keycloak user '$username', status ${response.status}",
				)
			}
		}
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
	}
}
