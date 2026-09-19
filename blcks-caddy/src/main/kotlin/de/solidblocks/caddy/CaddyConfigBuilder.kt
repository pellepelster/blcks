package de.solidblocks.caddy

import de.solidblocks.caddy.model.CaddyActiveHealthCheck
import de.solidblocks.caddy.model.CaddyApps
import de.solidblocks.caddy.model.CaddyAutomaticHttps
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.caddy.model.CaddyError
import de.solidblocks.caddy.model.CaddyErrorRoutes
import de.solidblocks.caddy.model.CaddyFileServer
import de.solidblocks.caddy.model.CaddyHandler
import de.solidblocks.caddy.model.CaddyHeaderOps
import de.solidblocks.caddy.model.CaddyHeaders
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

    /** The `default` log is set to exclude these records, so they are not written a second time. */
    fun accessLog(block: CaddyAccessLogBuilder.() -> Unit) {
        accessLog = CaddyAccessLogBuilder().apply(block).build()
    }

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

    /** A file rather than stdout keeps the records out of journald, which drops messages once rate limited. */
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

    /** Client addresses are personal data, so truncate them before they are written. */
    fun maskIpAddresses(
        ipv4Cidr: Int,
        ipv6Cidr: Int,
    ) {
        listOf("request>remote_ip", "request>client_ip").forEach {
            fields[it] = CaddyLogFieldFilter(filter = "ip_mask", ipv4Cidr = ipv4Cidr, ipv6Cidr = ipv6Cidr)
        }
    }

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

    /** Caddy keys access logging off the presence of the server's log settings, so an empty one turns it on. */
    fun enableAccessLog() {
        logs = CaddyServerLogs()
    }

    fun listen(vararg addresses: String) {
        listen.addAll(addresses)
    }

    fun route(block: CaddyRouteBuilder.() -> Unit) {
        routes.add(CaddyRouteBuilder().apply(block).build())
    }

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
    private val responseHeaders = linkedMapOf<String, String>()
    private var terminal: Boolean? = null

    /** Tags the access log records of this route, so they can be attributed without resolving the host name. */
    fun logField(
        key: String,
        value: String,
    ) {
        logFields.add(CaddyLogAppend(key, value))
    }

    /**
     * Sets one response header, replacing what an upstream sent under the same name. The header is
     * written for every response of this route, the ones the error routes answer with included.
     */
    fun responseHeader(
        name: String,
        value: String,
    ) {
        responseHeaders[name] = value
    }

    fun host(vararg hosts: String) {
        this.hosts.addAll(hosts)
    }

    fun path(vararg paths: String) {
        this.paths.addAll(paths)
    }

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
     * Fails the request with [statusCode], so the error routes of the server answer it, for
     * example with a themed page. A [respond] is written as it is and never reaches them.
     */
    fun error(
        statusCode: Int,
        message: String? = null,
    ) {
        handlers.add(CaddyError(statusCode = statusCode, error = message))
    }

    /**
     * [location] may use caddy placeholders, e.g. `https://{http.request.host}{http.request.uri}`.
     * The default 308 keeps method and body, so a redirected POST stays a POST.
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

    /** [uri] may use caddy placeholders, e.g. `/s3{http.request.uri}` to prefix the original uri. */
    fun rewrite(uri: String) {
        handlers.add(CaddyRewrite(uri = uri))
    }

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
        val headers =
            responseHeaders
                .takeIf { it.isNotEmpty() }
                ?.let {
                    CaddyHeaders(
                        response =
                            CaddyHeaderOps(
                                set = it.mapValues { (_, value) -> listOf(value) },
                                // the response is written by the handler that follows, and a
                                // proxied one carries the headers of the upstream
                                deferred = true,
                            ),
                    )
                }
        return CaddyRoute(
            match = match?.let { listOf(it) },
            // the log fields and the headers are passthrough handlers, so they have to run
            // before the handler answering the request, whatever order the dsl was called in
            handle = logFields.toList() + listOfNotNull(headers) + handlers.toList(),
            terminal = terminal,
        )
    }
}
