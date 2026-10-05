package de.solidblocks.keycloak

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "keycloak")
data class KeycloakProperties(
    val serverUrl: String,
    val publicUrl: String = serverUrl,
    val realm: String,
    val clientId: String,
    val cliClientId: String = "blcks-cli",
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
