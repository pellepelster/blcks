package de.solidblocks.caddy

import de.solidblocks.caddy.model.CaddyActiveHealthCheck
import de.solidblocks.caddy.model.CaddyApps
import de.solidblocks.caddy.model.CaddyAutomaticHttps
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.caddy.model.CaddyErrorRoutes
import de.solidblocks.caddy.model.CaddyFileServer
import de.solidblocks.caddy.model.CaddyHandler
import de.solidblocks.caddy.model.CaddyHealthChecks
import de.solidblocks.caddy.model.CaddyHttpApp
import de.solidblocks.caddy.model.CaddyIssuer
import de.solidblocks.caddy.model.CaddyLog
import de.solidblocks.caddy.model.CaddyLogAppend
import de.solidblocks.caddy.model.CaddyLogEncoder
import de.solidblocks.caddy.model.CaddyLogFieldFilter
import de.solidblocks.caddy.model.CaddyLogFilterAction
import de.solidblocks.caddy.model.CaddyLogWriter
import de.solidblocks.caddy.model.CaddyLogging
import de.solidblocks.caddy.model.CaddyMatch
import de.solidblocks.caddy.model.CaddyReverseProxy
import de.solidblocks.caddy.model.CaddyRewrite
import de.solidblocks.caddy.model.CaddyRoute
import de.solidblocks.caddy.model.CaddyServer
import de.solidblocks.caddy.model.CaddyServerLogs
import de.solidblocks.caddy.model.CaddyStaticResponse
import de.solidblocks.caddy.model.CaddyTlsApp
import de.solidblocks.caddy.model.CaddyTlsAutomation
import de.solidblocks.caddy.model.CaddyTlsPolicy
import de.solidblocks.caddy.model.CaddyUpstream

/**
 * Type-safe builder for a [CaddyConfig] (https://caddyserver.com/docs/json):
 *
 * ```
 * caddyConfig {
 *     server("pages") {
 *         listen(":80")
 *         route {
 *             host("blog.blcks.local")
 *             fileServer(root = "/srv/pages/blog")
 *         }
 *         route { respond(200, "ok") }
 *     }
 * }
 * ```
 */
fun caddyConfig(block: CaddyConfigBuilder.() -> Unit): CaddyConfig = CaddyConfigBuilder().apply(block).build()

@DslMarker
annotation class CaddyDsl

@CaddyDsl
class CaddyConfigBuilder {
    private val servers = linkedMapOf<String, CaddyServer>()
    private var acmeEmail: String? = null
    private var accessLog: CaddyLog? = null

    fun server(
        name: String,
        block: CaddyServerBuilder.() -> Unit,
    ) {
        servers[name] = CaddyServerBuilder().apply(block).build()
    }

    /**
     * Collects the access records of every server that calls
     * [CaddyServerBuilder.enableAccessLog]. The `default` log is set to exclude them, so
     * they are not written a second time to caddy's runtime output.
     */
    fun accessLog(block: CaddyAccessLogBuilder.() -> Unit) {
        accessLog = CaddyAccessLogBuilder().apply(block).build()
    }

    /**
     * Obtain certificates automatically from Let's Encrypt, registering with
     * [email] so the CA can send expiry notices.
     */
    fun automaticTls(email: String) {
        acmeEmail = email
    }

    fun build(): CaddyConfig =
        CaddyConfig(
            logging =
                accessLog?.let {
                    CaddyLogging(
                        mapOf(
                            ACCESS_LOG to it,
                            DEFAULT_LOG to CaddyLog(exclude = listOf(ACCESS_LOGGER)),
                        ),
                    )
                },
            apps =
                CaddyApps(
                    http = CaddyHttpApp(servers.toMap()),
                    tls =
                        acmeEmail?.let {
                            CaddyTlsApp(CaddyTlsAutomation(listOf(CaddyTlsPolicy(listOf(CaddyIssuer(email = it))))))
                        },
                ),
        )

    companion object {
        /** Namespace every http access logger lives under. */
        const val ACCESS_LOGGER = "http.log.access"

        const val ACCESS_LOG = "access"

        /** Caddy's built-in log, carrying the runtime output. */
        const val DEFAULT_LOG = "default"
    }
}

@CaddyDsl
class CaddyAccessLogBuilder {
    private var writer: CaddyLogWriter? = null
    private val fields = linkedMapOf<String, CaddyLogFieldFilter>()

    /**
     * Write to [filename], rolling it so the log stays bounded without an external
     * rotator. A file (rather than stdout) keeps the records out of journald, which
     * drops messages once its rate limit is hit.
     */
    fun file(
        filename: String,
        rollSizeMb: Int? = null,
        rollKeep: Int? = null,
        rollKeepDays: Int? = null,
    ) {
        writer =
            CaddyLogWriter(
                output = "file",
                filename = filename,
                roll = true,
                rollSizeMb = rollSizeMb,
                rollKeep = rollKeep,
                rollKeepDays = rollKeepDays,
            )
    }

    /** Truncates client addresses before they are written; they are personal data. */
    fun maskIpAddresses(
        ipv4Cidr: Int,
        ipv6Cidr: Int,
    ) {
        listOf("request>remote_ip", "request>client_ip").forEach {
            fields[it] = CaddyLogFieldFilter(filter = "ip_mask", ipv4Cidr = ipv4Cidr, ipv6Cidr = ipv6Cidr)
        }
    }

    /** Drops [parameters] from the logged uri, e.g. the signature of a presigned url. */
    fun deleteQueryParameters(vararg parameters: String) {
        fields["request>uri"] =
            CaddyLogFieldFilter(
                filter = "query",
                actions = parameters.map { CaddyLogFilterAction(type = "delete", parameter = it) },
            )
    }

    fun build(): CaddyLog {
        val json = CaddyLogEncoder(format = "json")
        return CaddyLog(
            writer = writer,
            encoder =
                if (fields.isEmpty()) {
                    json
                } else {
                    CaddyLogEncoder(format = "filter", wrap = json, fields = fields.toMap())
                },
            include = listOf(CaddyConfigBuilder.ACCESS_LOGGER),
        )
    }
}

@CaddyDsl
class CaddyServerBuilder {
    private val listen = mutableListOf<String>()
    private val routes = mutableListOf<CaddyRoute>()
    private var automaticHttps: CaddyAutomaticHttps? = null
    private var logs: CaddyServerLogs? = null

    /** Serve plain http only: no certificates are obtained and no https redirects added. */
    fun disableAutomaticHttps() {
        automaticHttps = CaddyAutomaticHttps(disable = true)
    }

    /**
     * Log every request this server answers. Caddy keys access logging off the presence
     * of the server's log settings, so an empty block is what turns it on; where the
     * records go is decided by [CaddyConfigBuilder.accessLog].
     */
    fun enableAccessLog() {
        logs = CaddyServerLogs()
    }

    fun listen(vararg addresses: String) {
        listen.addAll(addresses)
    }

    fun route(block: CaddyRouteBuilder.() -> Unit) {
        routes.add(CaddyRouteBuilder().apply(block).build())
    }

    /** Routes handling errors raised by the regular routes (e.g. proxy failures). */
    fun errors(block: CaddyErrorsBuilder.() -> Unit) {
        errorRoutes.addAll(CaddyErrorsBuilder().apply(block).build())
    }

    private val errorRoutes = mutableListOf<CaddyRoute>()

    fun build(): CaddyServer {
        require(listen.isNotEmpty()) { "a server must declare at least one listen address" }
        return CaddyServer(
            listen = listen.toList(),
            routes = routes.toList(),
            automaticHttps = automaticHttps,
            errors = errorRoutes.toList().ifEmpty { null }?.let { CaddyErrorRoutes(it) },
            logs = logs,
        )
    }
}

@CaddyDsl
class CaddyErrorsBuilder {
    private val routes = mutableListOf<CaddyRoute>()

    fun route(block: CaddyRouteBuilder.() -> Unit) {
        routes.add(CaddyRouteBuilder().apply(block).build())
    }

    fun build(): List<CaddyRoute> = routes.toList()
}

@CaddyDsl
class CaddyRouteBuilder {
    private val hosts = mutableListOf<String>()
    private val paths = mutableListOf<String>()
    private var protocol: String? = null
    private var expression: String? = null
    private val handlers = mutableListOf<CaddyHandler>()
    private val logFields = mutableListOf<CaddyLogAppend>()
    private var terminal: Boolean? = null

    /**
     * Adds `<key>: <value>` to the access log record of every request this route answers,
     * so records can be attributed without resolving the host name back to a resource.
     */
    fun logField(
        key: String,
        value: String,
    ) {
        logFields.add(CaddyLogAppend(key, value))
    }

    fun host(vararg hosts: String) {
        this.hosts.addAll(hosts)
    }

    fun path(vararg paths: String) {
        this.paths.addAll(paths)
    }

    /** Matches the protocol the request came in over: `http`, `https` or `grpc`. */
    fun protocol(protocol: String) {
        this.protocol = protocol
    }

    /** CEL expression matcher, e.g. `{http.error.status_code} in [502, 503, 504]` in error routes. */
    fun expression(expression: String) {
        this.expression = expression
    }

    fun respond(
        statusCode: Int,
        body: String? = null,
    ) {
        handlers.add(CaddyStaticResponse(statusCode = statusCode, body = body))
    }

    /**
     * Redirects to [location], which may use caddy placeholders, e.g.
     * `https://{http.request.host}{http.request.uri}` to keep host and path.
     * The default 308 keeps the method and body, so a redirected POST stays a POST.
     */
    fun redirect(
        location: String,
        statusCode: Int = 308,
    ) {
        handlers.add(
            CaddyStaticResponse(statusCode = statusCode, headers = mapOf("Location" to listOf(location))),
        )
    }

    fun fileServer(
        root: String,
        indexNames: List<String>? = null,
        statusCode: Int? = null,
    ) {
        handlers.add(CaddyFileServer(root = root, indexNames = indexNames, statusCode = statusCode))
    }

    /** Rewrites the request uri before the following handlers, e.g. `/s3{http.request.uri}`. */
    fun rewrite(uri: String) {
        handlers.add(CaddyRewrite(uri = uri))
    }

    /** Proxies to [upstreams], optionally probing [healthCheck] to fail fast on a dead backend. */
    fun reverseProxy(
        vararg upstreams: String,
        healthCheck: CaddyActiveHealthCheck? = null,
    ) {
        handlers.add(
            CaddyReverseProxy(
                upstreams = upstreams.map { CaddyUpstream(it) },
                healthChecks = healthCheck?.let { CaddyHealthChecks(active = it) },
            ),
        )
    }

    fun handler(handler: CaddyHandler) {
        handlers.add(handler)
    }

    fun terminal() {
        terminal = true
    }

    fun build(): CaddyRoute {
        require(handlers.isNotEmpty()) { "a route must declare at least one handler" }
        val match =
            CaddyMatch(
                host = hosts.toList().ifEmpty { null },
                path = paths.toList().ifEmpty { null },
                protocol = protocol,
                expression = expression,
            ).takeIf { it.host != null || it.path != null || it.protocol != null || it.expression != null }
        return CaddyRoute(
            match = match?.let { listOf(it) },
            // the log fields are passthrough handlers, so they have to run before the
            // handler answering the request, whatever order the dsl was called in
            handle = logFields.toList() + handlers.toList(),
            terminal = terminal,
        )
    }
}
