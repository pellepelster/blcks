package de.solidblocks.victorialogs

import de.solidblocks.base.replaceLoopbackUrlHost
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * VictoriaLogs has no authentication of its own, so it is reached through vmauth. The controller
 * queries with [username] and [password]; the shippers it deploys write with tokens signed with
 * [signingKey], a PKCS#8 P-256 private key as a pem or its base64 body, whose public half vmauth
 * holds (see [LogsTokenMinter]). The local stack runs its own vmauth and configures both; they are
 * empty only for an instance reached without one.
 */
@ConfigurationProperties(prefix = "victorialogs")
data class VictoriaLogsProperties(
    /** Where this controller reads, from where this controller runs. */
    val url: String,
    val username: String,
    val password: String,
    val signingKey: String = "",
    /**
     * Where a service machine's shipper writes, from where that machine runs. Empty unless the
     * two differ - see [effectiveIngestUrl].
     */
    val ingestUrl: String = "",
    /**
     * Base url of the metric store the machines' host metrics go to, empty to ship none. This is
     * the writing side alone: the controller reads the series back through [url], because the two
     * stores sit behind one proxy that routes them by path (see `VictoriaMetricsManager`).
     */
    val metricsUrl: String = "",
    /** Where a machine's shipper writes its metrics, when that differs - see [effectiveIngestUrl]. */
    val metricsIngestUrl: String = "",
) {
    /**
     * What a machine is told to ship its journal to. [url] is where this controller reads, which is
     * the same address only while both sides can use it; a deployed environment points both at the
     * store's vmauth hostname.
     *
     * A loopback [url] names the controller's own machine, so a service machine handed it would
     * ship to itself. Only then is the host swapped for the address another machine reaches this
     * one at; every other url is passed on untouched.
     *
     * [ingestUrl] overrides both, for a separate ingest endpoint or a host with several routes.
     */
    val effectiveIngestUrl: String by lazy {
        ingestUrl.trim().ifEmpty { url.replaceLoopbackUrlHost() }
    }

    /**
     * The same resolution for the metric store, and null when there is none configured: a machine
     * told no address ships no metrics, rather than being pointed at something that is not there.
     */
    val effectiveMetricsIngestUrl: String? by lazy {
        metricsIngestUrl.trim().ifEmpty { metricsUrl.trim().ifEmpty { null }?.replaceLoopbackUrlHost() }
    }

    init {
        require(url.isNotBlank()) { "victorialogs.url must not be blank" }
    }
}
