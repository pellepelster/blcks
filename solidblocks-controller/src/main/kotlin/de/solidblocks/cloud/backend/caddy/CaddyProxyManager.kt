package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.caddy.CaddyException
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.caddyConfig
import de.solidblocks.caddy.model.CaddyActiveHealthCheck
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.cloud.backend.domain.DomainsService
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.core.utils.isOpenApiProfile
import de.solidblocks.keycloak.KeycloakProperties
import de.solidblocks.s3.S3Properties
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.boot.web.context.WebServerApplicationContext
import org.springframework.context.annotation.Lazy
import org.springframework.context.event.EventListener
import org.springframework.core.env.Environment
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.net.URI
import java.util.concurrent.TimeUnit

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
 *   its bucket data directory (see [S3Properties.dataDirWeb])
 *
 * Unless `solidblocks.ssl-disable` is set, the hosts are served over https with
 * certificates obtained automatically from Let's Encrypt.
 *
 * It is reconciled on startup, whenever a page service changes, and periodically
 * (see [reconcilePeriodically]) — the periodic push heals a caddy that was not up
 * yet at startup or was restarted (losing every pushed site). Caddy being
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
    @Lazy private val domainsService: DomainsService,
    private val s3Properties: S3Properties,
    /** Directory the maintenance page is visible under *inside Caddy*. */
    @Value("\${caddy.error-pages-root:/srv/error-pages}")
    private val errorPagesRoot: String,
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
    ) = "${s3Properties.dataDirWeb}/$tenantName-$pageName/data"

    @EventListener(ApplicationReadyEvent::class)
    fun reconcileOnStartup(event: ApplicationReadyEvent) {
        // nothing to serve without a web server (e.g. non-web test contexts)
        if (event.applicationContext !is WebServerApplicationContext) {
            return
        }

        reconcile()
    }

    /**
     * Periodic self-healing push: covers the startup race (caddy not yet up when
     * the [reconcileOnStartup] push ran) and a restarted caddy, which boots from
     * its default Caddyfile and has lost every pushed site. The push is
     * idempotent, so repeating it is cheap; logging only reports changes.
     */
    @Scheduled(
        initialDelayString = "\${caddy.reconcile-interval-seconds:30}",
        fixedDelayString = "\${caddy.reconcile-interval-seconds:30}",
        timeUnit = TimeUnit.SECONDS,
    )
    fun reconcilePeriodically() = reconcile()

    /** The last successfully pushed config; keeps the periodic success logging to changes. */
    private var lastPushed: CaddyConfig? = null
    private var lastAttemptFailed = false

    /** Rebuilds the whole configuration and pushes it to Caddy. */
    @Synchronized
    fun reconcile() {
        if (environment.isOpenApiProfile()) {
            return
        }

        val pages = pages()
        val config = config(pages)
        try {
            caddyManager.updateApps(config)
            if (lastAttemptFailed || config != lastPushed) {
                logger.info { "configured caddy at '${caddyManager.adminUrl}' for '$apiHost', '$idpHost' and ${pages.size} page(s)" }
            }
            lastPushed = config
            lastAttemptFailed = false
        } catch (e: CaddyException) {
            logger.warn(e) { "caddy at '${caddyManager.adminUrl}' rejected the configuration" }
            lastAttemptFailed = true
        } catch (e: Exception) {
            // expected while caddy is still starting; only the first failure warns,
            // the periodic reconcile keeps retrying quietly
            val message =
                { "caddy at '${caddyManager.adminUrl}' is not reachable (${e.message}), retrying periodically" }
            if (lastAttemptFailed) logger.debug(message) else logger.warn(message)
            lastAttemptFailed = true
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

                // no active health checks on the routes proxying to this application:
                // it pushes this config, so it is up, and a dial failure still routes
                // into the maintenance error page below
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
                    reverseProxy(hostAndPort(keycloakProperties.serverUrl), healthCheck = keycloakHealthCheck())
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

                    page.domains.forEach { domain ->
                        route {
                            host(domain)
                            fileServer(
                                root = pageRoot(page.tenantName, page.pageName),
                                indexNames = listOf("index.html"),
                            )
                            terminal()
                        }
                    }
                }

                // an unhealthy or unreachable upstream surfaces as a proxy error;
                // serve the maintenance page instead of a bare error. Other error
                // statuses (e.g. a page's 404) keep caddy's default handling.
                errors {
                    route {
                        expression("{http.error.status_code} in [502, 503, 504]")
                        rewrite("/maintenance.html")
                        fileServer(root = errorPagesRoot, statusCode = 503)
                        terminal()
                    }
                }
            }
        }

    /**
     * Probe for the keycloak route: with KC_HEALTH_ENABLED, keycloak serves
     * readiness on its management port. An unready keycloak is marked unhealthy,
     * so idp requests fail fast into the maintenance error route.
     */
    private fun keycloakHealthCheck() =
        CaddyActiveHealthCheck(
            uri = "/health/ready",
            port = KEYCLOAK_MANAGEMENT_PORT,
            interval = "10s",
            timeout = "3s",
            expectStatus = 200,
        )

    companion object {
        /** Keycloak's fixed management port, serving the health endpoints when KC_HEALTH_ENABLED is set. */
        const val KEYCLOAK_MANAGEMENT_PORT = 9000

        /** Path the S3 API is mounted under in the application. */
        const val S3_PATH_PREFIX = "/s3"

        /** Path the application serves the console under. */
        const val CONSOLE_PATH = "/console"
    }

    data class Page(
        val tenantName: String,
        val pageName: String,
        val domains: List<String>,
    )

    fun pages(): List<Page> =
        tenantsService.list(adminPermissions()).flatMap { tenant ->
            servicesService
                .listByType(tenant.id, PagesService.TYPE, ResourcePermissions.tenantPermissions(tenant.name))
                .map {
                    Page(
                        tenant.name.name,
                        it.name.name,
                        domainsService
                            .listForService(it.id, ResourcePermissions.tenantPermissions(tenant.name))
                            .map { it.name.name },
                    )
                }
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
