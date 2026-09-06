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
     * The timeouts are the point of building the http client by hand: without them a request waits
     * for as long as Keycloak takes, and one Keycloak call - sending a registration email - waits
     * for Keycloak's own smtp connection. A mail server that accepts the connection and then says
     * nothing would otherwise hold a request thread of this application for as long as it likes.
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
         * The longest of these calls is the one that makes Keycloak send an email, and it answers
         * only once its own smtp exchange is over. Long enough for a slow mail server, short
         * enough that a request that waits for it still ends inside a browser's patience.
         */
        private const val READ_TIMEOUT_SECONDS = 15L
    }
}
