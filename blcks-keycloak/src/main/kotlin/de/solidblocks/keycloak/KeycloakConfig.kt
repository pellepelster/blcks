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
    /**
     * The admin client every Keycloak call of the application goes through.
     *
     * The timeouts are why the http client is built by hand: without them a request waits as long
     * as Keycloak takes, and sending a registration email waits for Keycloak's own smtp connection.
     * A mail server that says nothing would hold a request thread indefinitely.
     */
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
        /** Keycloak is a container on the same network; a connection that is not made at once is not coming. */
        private const val CONNECT_TIMEOUT_SECONDS = 5L

        /**
         * The longest call makes Keycloak send an email and answers only once its smtp exchange is
         * over. Long enough for a slow mail server, short enough for a browser's patience.
         */
        private const val READ_TIMEOUT_SECONDS = 15L
    }
}
