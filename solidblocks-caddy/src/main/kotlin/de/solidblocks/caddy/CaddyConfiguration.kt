package de.solidblocks.caddy

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@EnableConfigurationProperties(CaddyProperties::class)
class CaddyConfiguration {
    @Bean
    fun caddyManager(properties: CaddyProperties) = CaddyManager(properties.adminUrl)
}
