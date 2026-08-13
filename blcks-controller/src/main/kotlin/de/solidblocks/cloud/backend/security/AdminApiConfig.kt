package de.solidblocks.cloud.backend.security

import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.security.SecureRandom
import java.util.Base64

@Configuration
@EnableConfigurationProperties(SolidblocksAdminConfiguration::class)
class AdminApiConfig {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun adminApiToken(properties: SolidblocksAdminConfiguration): AdminApiToken {
        val configured = properties.token?.takeIf { it.isNotBlank() }
        val token =
            configured ?: generateToken().also {
                log.warn("no admin api token configured, generated a random one: {}", it)
            }

        return AdminApiToken(token)
    }

    private fun generateToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
