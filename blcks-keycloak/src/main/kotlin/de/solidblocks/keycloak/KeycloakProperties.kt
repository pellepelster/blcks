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
    /**
     * The console's client. It is also what a registration email's redirect is issued against, so
     * it names the client a person arrives back in - not merely one whose tokens are accepted.
     */
    val clientId: String,
    /**
     * The CLI's client. `blcks-cli auth login` uses the device authorization grant, which the console's
     * client does not offer, so the two sign in as different clients and their tokens name
     * different ones in `azp`. Both are ours, and the api accepts both.
     */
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
