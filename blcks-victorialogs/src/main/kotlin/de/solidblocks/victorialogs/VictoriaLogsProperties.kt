package de.solidblocks.victorialogs

import de.solidblocks.base.primaryIpAddress
import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.InetAddress
import java.net.URI

/**
 * VictoriaLogs has no authentication of its own, so it is reached through vmauth. The controller
 * queries with [username]/[password]; the shippers it deploys onto service machines write with
 * tokens the controller signs with [signingKey], a PKCS#8 P-256 private key - a pem or its
 * base64 body - whose public half vmauth holds (see [LogsTokenMinter]). The local development
 * stack runs a vmauth of its own and configures both (see the controller's `application-local.yml`);
 * they are empty only for an instance reached without one.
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
     * Base url of the metric store the machines' host metrics go to, empty to ship none. The
     * controller does not read from it yet - it only tells the machines where it is.
     */
    val metricsUrl: String = "",
    /** Where a machine's shipper writes its metrics, when that differs - see [effectiveIngestUrl]. */
    val metricsIngestUrl: String = "",
) {
    /**
     * What a machine is told to ship its journal to. [url] is where *this* controller reads, which
     * is the same address only as long as both sides can use it: a deployed environment points
     * both at the store's vmauth hostname, and there is nothing to resolve.
     *
     * A loopback [url] is the case where they differ. It names the controller's own machine, so a
     * service machine handed it would ship to itself - which is what the local stack's default of
     * `http://localhost:9428` does to a libvirt vm. Only then is the host swapped for the address
     * another machine reaches this one at; every other url is passed on untouched, so a working
     * configuration is never rewritten.
     *
     * [ingestUrl] overrides the lot, for when the address that machines reach the store at is
     * neither of the two - a separate ingest endpoint, or a host with more than one route.
     */
    val effectiveIngestUrl: String by lazy {
        ingestUrl.trim().ifEmpty { url.replaceLoopbackHost() }
    }

    /**
     * The same resolution for the metric store, and null when there is none configured: a machine
     * told no address ships no metrics, rather than being pointed at something that is not there.
     */
    val effectiveMetricsIngestUrl: String? by lazy {
        metricsIngestUrl.trim().ifEmpty { metricsUrl.trim().ifEmpty { null }?.replaceLoopbackHost() }
    }

    init {
        require(url.isNotBlank()) { "victorialogs.url must not be blank" }
    }
}

/**
 * The url with its host swapped for [primaryIpAddress] when it points at loopback, unchanged
 * otherwise. An unparseable or hostless url is returned as it is: it is not this property's job
 * to reject one, and the shipper's own configuration is where a bad address shows up.
 */
private fun String.replaceLoopbackHost(): String =
    runCatching {
        val uri = URI(this)
        val host = uri.host ?: return this
        if (!host.isLoopbackHost()) return this

        URI(uri.scheme, uri.userInfo, primaryIpAddress(), uri.port, uri.path, uri.query, uri.fragment).toString()
    }.getOrDefault(this)

/** An ip literal, which resolves without asking a name server: dotted quad or ipv6. */
private val IP_LITERAL = Regex("^[0-9.]+$|^[0-9a-fA-F:]+$")

/**
 * Whether the host names this machine. `localhost` by name, or an address literal in 127.0.0.0/8
 * or ::1 - a literal is decided without a lookup, and any other hostname is left alone rather
 * than resolved: this runs while the application starts, and a deployed store's hostname must
 * not turn that into a dns query.
 */
private fun String.isLoopbackHost(): Boolean {
    if (equals("localhost", ignoreCase = true)) return true

    val literal = removeSurrounding("[", "]")
    if (!literal.matches(IP_LITERAL)) return false

    return runCatching { InetAddress.getByName(literal).isLoopbackAddress }.getOrDefault(false)
}
