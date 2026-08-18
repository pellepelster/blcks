package de.solidblocks.caddy

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "caddy")
data class CaddyProperties(
    val adminUrl: String,
) {
    init {
        require(adminUrl.isNotBlank()) { "caddy.admin-url must not be blank" }
    }
}
