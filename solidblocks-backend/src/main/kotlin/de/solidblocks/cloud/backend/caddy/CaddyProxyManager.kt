package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.caddy.CaddyException
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.caddyConfig
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.boot.web.context.WebServerApplicationContext
import org.springframework.context.event.EventListener
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.net.URI

/**
 * Keeps the Caddy configuration for the blcks hosts in sync. On startup the API host
 * `api.<root-domain>` is configured to reverse proxy to this application, so the
 * console and the CLI reach the backend through Caddy instead of its port.
 *
 * Caddy being unavailable is logged, not fatal: the backend stays usable on its own
 * port (and local development may run without the Caddy container).
 */
@Component
class CaddyProxyManager(
    private val caddyManager: CaddyManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    val apiHost: String get() = "api.${baseConfiguration.rootDomain}"

    @EventListener(ApplicationReadyEvent::class)
    fun configureApiProxy(event: ApplicationReadyEvent) {
        if (environment.isOpenApiProfile()) {
            return
        }

        // nothing to proxy without a web server (e.g. non-web test contexts)
        if (event.applicationContext !is WebServerApplicationContext) {
            return
        }

        try {
            caddyManager.updateApps(apiProxyConfig())
            logger.info { "configured caddy to proxy '$apiHost' to '${baseConfiguration.localAddress}'" }
        } catch (e: CaddyException) {
            logger.warn(e) { "could not configure caddy for '$apiHost'" }
        } catch (e: Exception) {
            logger.warn(e) { "caddy is not reachable, '$apiHost' is not configured" }
        }
    }

    fun apiProxyConfig(): CaddyConfig =
        caddyConfig {
            server("blcks") {
                listen(":80")
                route {
                    host(apiHost)
                    reverseProxy(upstream())
                    terminal()
                }
            }
        }

    /** `host:port` of the configured local address, as caddy dials upstreams. */
    private fun upstream(): String {
        val address = URI(baseConfiguration.localAddress)
        val port =
            if (address.port != -1) {
                address.port
            } else if (address.scheme == "https") {
                443
            } else {
                80
            }
        return "${address.host}:$port"
    }
}
