package de.solidblocks.cloud.backend.security

import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.security.SecureRandom
import java.util.Base64

/**
 * Resolves the admin API token from [AdminApiProperties]. If no token is
 * configured a cryptographically random one is generated at startup and logged
 * once, so a fresh deployment is reachable via the admin API without prior
 * configuration.
 */
@Configuration
@EnableConfigurationProperties(AdminApiProperties::class)
class AdminApiConfig {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun adminApiToken(properties: AdminApiProperties): AdminApiToken {
        val configured = properties.token?.takeIf { it.isNotBlank() }
        val token =
            configured ?: generateToken().also {
                log.warn("no admin api token configured (admin-api.token), generated a random one: {}", it)
            }
        return AdminApiToken(token)
    }

    private fun generateToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
