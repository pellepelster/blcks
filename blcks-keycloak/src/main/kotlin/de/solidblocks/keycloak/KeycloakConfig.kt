package de.solidblocks.keycloak

import org.keycloak.OAuth2Constants
import org.keycloak.admin.client.Keycloak
import org.keycloak.admin.client.KeycloakBuilder
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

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

    @Bean
    fun keycloakManager(
        keycloak: Keycloak,
        properties: KeycloakProperties,
    ) = KeycloakManager(keycloak, properties)
}
