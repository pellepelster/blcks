package de.solidblocks.keycloak

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * [serverUrl] is how the backend reaches Keycloak directly (admin API, proxy upstream) and is never
 * shown to browsers; [publicUrl] is what browsers see (Keycloak's KC_HOSTNAME) and what tokens carry
 * as issuer. They only differ when a proxy sits in front.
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
    data class Admin(
        val realm: String,
        val clientId: String,
        val username: String,
        val password: String,
    )
}
