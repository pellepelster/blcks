package de.solidblocks.victorialogs

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * VictoriaLogs has no authentication of its own, so it is reached through vmauth. The controller
 * queries with [username]/[password]; the shippers it deploys onto service machines write with
 * tokens the controller signs with [signingKey], a PKCS#8 P-256 private key - a pem or its
 * base64 body - whose public half vmauth holds (see [LogsTokenMinter]). Both are empty for an instance without vmauth, which is
 * what the local development stack runs.
 */
@ConfigurationProperties(prefix = "victorialogs")
data class VictoriaLogsProperties(
    val url: String,
    val username: String,
    val password: String,
    val signingKey: String = "",
) {
    init {
        require(url.isNotBlank()) { "victorialogs.url must not be blank" }
    }
}
