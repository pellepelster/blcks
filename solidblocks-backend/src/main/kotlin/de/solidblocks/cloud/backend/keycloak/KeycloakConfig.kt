package de.solidblocks.cloud.backend.keycloak

import org.keycloak.OAuth2Constants
import org.keycloak.admin.client.Keycloak
import org.keycloak.admin.client.KeycloakBuilder
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Wires the Keycloak admin client from [KeycloakProperties]. The client is lazy:
 * it only authenticates on first use, so the app starts without Keycloak being
 * reachable.
 */
@Configuration
@EnableConfigurationProperties(KeycloakProperties::class)
class KeycloakConfig {
    @Bean
    fun keycloak(properties: KeycloakProperties): Keycloak {
        val admin = properties.admin
        return KeycloakBuilder
            .builder()
            .serverUrl(properties.serverUrl)
            .realm(admin.realm)
            .clientId(admin.clientId)
            .grantType(OAuth2Constants.PASSWORD)
            .username(admin.username)
            .password(admin.password)
            .build()
    }
}
