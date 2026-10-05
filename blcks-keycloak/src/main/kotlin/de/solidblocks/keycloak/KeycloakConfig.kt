package de.solidblocks.keycloak

import jakarta.ws.rs.client.ClientBuilder
import org.keycloak.OAuth2Constants
import org.keycloak.admin.client.Keycloak
import org.keycloak.admin.client.KeycloakBuilder
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.util.concurrent.TimeUnit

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
            .resteasyClient(
                ClientBuilder
                    .newBuilder()
                    .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .build(),
            ).build()
    }

    @Bean
    fun keycloakManager(
        keycloak: Keycloak,
        properties: KeycloakProperties,
    ) = KeycloakManager(keycloak, properties)

    companion object {
        private const val CONNECT_TIMEOUT_SECONDS = 5L

        private const val READ_TIMEOUT_SECONDS = 15L
    }
}
