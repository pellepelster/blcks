package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.caddy.CaddyException
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.caddyConfig
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.core.utils.isOpenApiProfile
import de.solidblocks.keycloak.KeycloakProperties
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.boot.web.context.WebServerApplicationContext
import org.springframework.context.annotation.Lazy
import org.springframework.context.event.EventListener
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.net.URI

/**
 * Owns the Caddy configuration for the blcks hosts. Caddy serves one config document,
 * so it is always rebuilt as a whole and pushed with `updateApps`:
 *
 * - `api.<root-domain>` reverse proxies to this application, so the console and the
 *   CLI reach the backend through Caddy instead of its port
 * - `s3.<root-domain>` reverse proxies to this application's S3 API, so buckets are
 *   addressed at the root of a dedicated host (`s3://<bucket>` instead of `/s3/<bucket>`)
 * - `idp.<root-domain>` reverse proxies to Keycloak, so the login flow runs on a
 *   blcks host name instead of Keycloak's own address
 * - `console.<root-domain>` reverse proxies to this application, which serves the
 *   console (the Angular frontend baked into the jar) statically under /console
 * - `<page service name>.<tenant name>.<root-domain>` serves each page service from
 *   its bucket data directory (see [pagesRoot])
 *
 * Unless `solidblocks.ssl-disable` is set, the hosts are served over https with
 * certificates obtained automatically from Let's Encrypt.
 *
 * It is reconciled on startup and whenever a page service changes. Caddy being
 * unavailable is logged, not fatal: the backend stays usable on its own port (and
 * local development may run without the Caddy container).
 */
@Component
class CaddyProxyManager(
    private val caddyManager: CaddyManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
    private val keycloakProperties: KeycloakProperties,
    // both reach back into the service layer, which collects the service managers
    @Lazy private val tenantsService: TenantsService,
    @Lazy private val servicesService: ServicesService,
    /**
     * Directory the S3 storage backend's buckets are visible under *inside Caddy*
     * (the local compose stack mounts the storage root there).
     */
    @Value("\${caddy.pages-root:/srv/pages}")
    private val pagesRoot: String,
) {
    private val logger = KotlinLogging.logger {}

    val apiHost: String get() = "api.${baseConfiguration.rootDomain}"

    val s3Host: String get() = "s3.${baseConfiguration.rootDomain}"

    val idpHost: String get() = "idp.${baseConfiguration.rootDomain}"

    val consoleHost: String get() = "console.${baseConfiguration.rootDomain}"

    /** Address the CA registers the certificates under. */
    val acmeEmail: String get() = "info@${baseConfiguration.rootDomain}"

    /** Address S3 clients (e.g. `hugo deploy`) use as their endpoint. */
    val s3Endpoint: String get() = "http://$s3Host"

    /** Host name a page service is served under. */
    fun pageHost(
        tenantName: String,
        pageName: String,
    ) = "$pageName.$tenantName.${baseConfiguration.rootDomain}"

    /** Directory the page's uploaded files live in, as seen by Caddy. */
    fun pageRoot(
        tenantName: String,
        pageName: String,
    ) = "$pagesRoot/$tenantName-$pageName/data"

    @EventListener(ApplicationReadyEvent::class)
    fun reconcileOnStartup(event: ApplicationReadyEvent) {
        // nothing to serve without a web server (e.g. non-web test contexts)
        if (event.applicationContext !is WebServerApplicationContext) {
            return
        }

        reconcile()
    }

    /** Rebuilds the whole configuration and pushes it to Caddy. */
    fun reconcile() {
        if (environment.isOpenApiProfile()) {
            return
        }

        try {
            caddyManager.updateApps(config())
            logger.info { "configured caddy at '${caddyManager.adminUrl}' for '$apiHost', '$idpHost' and ${pages().size} page(s)" }
        } catch (e: CaddyException) {
            logger.warn(e) { "caddy at '${caddyManager.adminUrl}' rejected the configuration" }
        } catch (e: Exception) {
            logger.warn(e) { "caddy at '${caddyManager.adminUrl}' is not reachable, its configuration is unchanged" }
        }
    }

    fun config(): CaddyConfig = config(pages())

    fun config(pages: List<Page>): CaddyConfig =
        caddyConfig {
            if (!baseConfiguration.sslDisable) {
                automaticTls(acmeEmail)
            }

            server("blcks") {
                if (baseConfiguration.sslDisable) {
                    // no certificate can be issued for a domain without public dns, and
                    // caddy would otherwise redirect every request to https
                    listen(":80")
                    disableAutomaticHttps()
                } else {
                    listen(":80", ":443")
                }

                route {
                    host(apiHost)
                    reverseProxy(upstream())
                    terminal()
                }

                route {
                    host(s3Host)
                    // the S3 API is mounted under /s3 in the application, but clients
                    // address buckets at the root of this host
                    rewrite("$S3_PATH_PREFIX{http.request.uri}")
                    reverseProxy(upstream())
                    terminal()
                }

                route {
                    host(idpHost)
                    reverseProxy(hostAndPort(keycloakProperties.serverUrl))
                    terminal()
                }

                route {
                    host(consoleHost)
                    // the console is mounted under /console in the application, but
                    // browsers address it at the root of this host
                    rewrite("$CONSOLE_PATH{http.request.uri}")
                    reverseProxy(upstream())
                    terminal()
                }

                pages.forEach { page ->
                    route {
                        host(pageHost(page.tenantName, page.pageName))
                        fileServer(root = pageRoot(page.tenantName, page.pageName), indexNames = listOf("index.html"))
                        terminal()
                    }
                }
            }
        }

    companion object {
        /** Path the S3 API is mounted under in the application. */
        const val S3_PATH_PREFIX = "/s3"

        /** Path the application serves the console under. */
        const val CONSOLE_PATH = "/console"
    }

    data class Page(
        val tenantName: String,
        val pageName: String,
    )

    fun pages(): List<Page> =
        tenantsService.list(adminPermissions()).flatMap { tenant ->
            servicesService
                .listByType(tenant.id, PagesService.TYPE, ResourcePermissions.tenantPermissions(tenant.name))
                .map { Page(tenant.name.name, it.name.name) }
        }

    /** `host:port` of the configured local address, as caddy dials upstreams. */
    private fun upstream(): String = hostAndPort(baseConfiguration.localAddress)

    /** `host:port` of an absolute url, as caddy dials upstreams. */
    private fun hostAndPort(url: String): String {
        val address = URI(url)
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
