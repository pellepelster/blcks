package de.solidblocks.victorialogs

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * VictoriaLogs has no authentication of its own, so it is reached through vmauth. [password] is empty
 * for an instance without vmauth, which is what the local development stack runs.
 */
@ConfigurationProperties(prefix = "victorialogs")
data class VictoriaLogsProperties(
    val url: String,
    val username: String,
    val password: String,
) {
    init {
        require(url.isNotBlank()) { "victorialogs.url must not be blank" }
    }
}
