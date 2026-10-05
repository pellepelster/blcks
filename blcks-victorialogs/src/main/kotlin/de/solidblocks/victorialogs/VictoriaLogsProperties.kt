package de.solidblocks.victorialogs

import de.solidblocks.base.replaceLoopbackUrlHost
import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "victorialogs")
data class VictoriaLogsProperties(
    val url: String,
    val username: String,
    val password: String,
    val signingKey: String = "",
    val ingestUrl: String = "",
    val metricsUrl: String = "",
    val metricsIngestUrl: String = "",
) {
    val effectiveIngestUrl: String by lazy {
        ingestUrl.trim().ifEmpty { url.replaceLoopbackUrlHost() }
    }

    val effectiveMetricsIngestUrl: String? by lazy {
        metricsIngestUrl.trim().ifEmpty { metricsUrl.trim().ifEmpty { null }?.replaceLoopbackUrlHost() }
    }

    init {
        require(url.isNotBlank()) { "victorialogs.url must not be blank" }
    }
}
