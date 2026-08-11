package de.solidblocks.victorialogs

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Connection information for the environment's VictoriaLogs, which is reached through
 * vmauth rather than directly: VictoriaLogs has no authentication of its own.
 *
 * @property url base url of the vmauth endpoint in front of VictoriaLogs
 * @property username vmauth account to query with; it only needs the /select/ paths
 * @property password password of [username]; empty for an instance without vmauth,
 *   which is what the local development stack runs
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
