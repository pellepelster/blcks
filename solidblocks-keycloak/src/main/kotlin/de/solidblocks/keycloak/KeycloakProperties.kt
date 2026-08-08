package de.solidblocks.keycloak

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Connection information for the Keycloak instance that the backend provisions
 * users in.
 *
 * @property serverUrl base URL the backend reaches Keycloak under directly
 *   (e.g. http://keycloak:8080); used for the admin API and as the proxy
 *   upstream, never shown to browsers
 * @property publicUrl base URL browsers reach Keycloak under (e.g.
 *   https://idp.example.com, Keycloak's KC_HOSTNAME); tokens carry it as
 *   issuer. Defaults to [serverUrl] for setups without a proxy in front.
 * @property realm realm new users are created in
 * @property clientId client the registration email's action link redirects through
 * @property appRedirectUri URI the user lands on after completing the email actions
 * @property admin admin credentials used to authenticate against Keycloak
 */
@ConfigurationProperties(prefix = "keycloak")
data class KeycloakProperties(
    val serverUrl: String,
    val publicUrl: String = serverUrl,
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
