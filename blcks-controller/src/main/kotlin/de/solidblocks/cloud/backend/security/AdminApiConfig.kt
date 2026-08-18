package de.solidblocks.cloud.backend.security

import de.solidblocks.base.RandomSecrets
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@EnableConfigurationProperties(SolidblocksAdminConfiguration::class)
class AdminApiConfig {
    private val logger = KotlinLogging.logger {}

    @Bean
    fun adminApiToken(properties: SolidblocksAdminConfiguration): AdminApiToken {
        val configured = properties.token?.takeIf { it.isNotBlank() }
        val token =
            configured ?: RandomSecrets.urlSafeToken().also {
                logger.warn { "no admin api token configured, generated a random one: $it" }
            }

        return AdminApiToken(token)
    }
}
