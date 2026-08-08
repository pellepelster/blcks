package de.solidblocks.caddy

import de.solidblocks.caddy.model.CaddyApps
import de.solidblocks.caddy.model.CaddyAutomaticHttps
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.caddy.model.CaddyFileServer
import de.solidblocks.caddy.model.CaddyHandler
import de.solidblocks.caddy.model.CaddyHttpApp
import de.solidblocks.caddy.model.CaddyIssuer
import de.solidblocks.caddy.model.CaddyMatch
import de.solidblocks.caddy.model.CaddyReverseProxy
import de.solidblocks.caddy.model.CaddyRewrite
import de.solidblocks.caddy.model.CaddyRoute
import de.solidblocks.caddy.model.CaddyServer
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

    fun server(
        name: String,
        block: CaddyServerBuilder.() -> Unit,
    ) {
        servers[name] = CaddyServerBuilder().apply(block).build()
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
            apps =
                CaddyApps(
                    http = CaddyHttpApp(servers.toMap()),
                    tls =
                        acmeEmail?.let {
                            CaddyTlsApp(CaddyTlsAutomation(listOf(CaddyTlsPolicy(listOf(CaddyIssuer(email = it))))))
                        },
                ),
        )
}

@CaddyDsl
class CaddyServerBuilder {
    private val listen = mutableListOf<String>()
    private val routes = mutableListOf<CaddyRoute>()
    private var automaticHttps: CaddyAutomaticHttps? = null

    /** Serve plain http only: no certificates are obtained and no https redirects added. */
    fun disableAutomaticHttps() {
        automaticHttps = CaddyAutomaticHttps(disable = true)
    }

    fun listen(vararg addresses: String) {
        listen.addAll(addresses)
    }

    fun route(block: CaddyRouteBuilder.() -> Unit) {
        routes.add(CaddyRouteBuilder().apply(block).build())
    }

    fun build(): CaddyServer {
        require(listen.isNotEmpty()) { "a server must declare at least one listen address" }
        return CaddyServer(listen = listen.toList(), routes = routes.toList(), automaticHttps = automaticHttps)
    }
}

@CaddyDsl
class CaddyRouteBuilder {
    private val hosts = mutableListOf<String>()
    private val paths = mutableListOf<String>()
    private val handlers = mutableListOf<CaddyHandler>()
    private var terminal: Boolean? = null

    fun host(vararg hosts: String) {
        this.hosts.addAll(hosts)
    }

    fun path(vararg paths: String) {
        this.paths.addAll(paths)
    }

    fun respond(
        statusCode: Int,
        body: String? = null,
    ) {
        handlers.add(CaddyStaticResponse(statusCode = statusCode, body = body))
    }

    fun fileServer(
        root: String,
        indexNames: List<String>? = null,
    ) {
        handlers.add(CaddyFileServer(root = root, indexNames = indexNames))
    }

    /** Rewrites the request uri before the following handlers, e.g. `/s3{http.request.uri}`. */
    fun rewrite(uri: String) {
        handlers.add(CaddyRewrite(uri = uri))
    }

    fun reverseProxy(vararg upstreams: String) {
        handlers.add(CaddyReverseProxy(upstreams = upstreams.map { CaddyUpstream(it) }))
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
            ).takeIf { it.host != null || it.path != null }
        return CaddyRoute(
            match = match?.let { listOf(it) },
            handle = handlers.toList(),
            terminal = terminal,
        )
    }
}
