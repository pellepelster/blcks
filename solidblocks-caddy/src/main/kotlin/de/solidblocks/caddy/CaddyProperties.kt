package de.solidblocks.caddy

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Connection information for the Caddy instance serving deployed pages.
 *
 * @property adminUrl base URL of the Caddy admin API (e.g. http://localhost:2019)
 */
@ConfigurationProperties(prefix = "caddy")
data class CaddyProperties(
    val adminUrl: String,
) {
    init {
        require(adminUrl.isNotBlank()) { "caddy.admin-url must not be blank" }
    }
}
