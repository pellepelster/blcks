package de.solidblocks.cloud.backend.keycloak

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Connection information for the Keycloak instance that the backend provisions
 * users in.
 *
 * @property serverUrl base URL of the Keycloak server (e.g. http://localhost:8081)
 * @property realm realm new users are created in
 * @property clientId client the registration email's action link redirects through
 * @property appRedirectUri URI the user lands on after completing the email actions
 * @property admin admin credentials used to authenticate against Keycloak
 */
@ConfigurationProperties(prefix = "keycloak")
data class KeycloakProperties(
    val serverUrl: String,
    val realm: String,
    val clientId: String,
    val appRedirectUri: String,
    val admin: Admin,
) {
    /**
     * Admin credentials used to obtain a token for the Keycloak admin API.
     *
     * @property realm realm to authenticate against (e.g. master)
     * @property clientId client id used for the password grant (e.g. admin-cli)
     * @property username admin username
     * @property password admin password
     */
    data class Admin(
        val realm: String,
        val clientId: String,
        val username: String,
        val password: String,
    )
}
