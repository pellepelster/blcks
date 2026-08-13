package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.caddy.CaddyException
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.caddyConfig
import de.solidblocks.caddy.model.CaddyActiveHealthCheck
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainsService
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceEntity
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
 *   its own data directory (see [pageRoot] and [S3Properties.dataDirWeb])
 * - the bare `<root-domain>` redirects to the console, since nothing is served there
 *
 * Unless `solidblocks.ssl-disable` is set, the hosts are served over https with
 * certificates obtained automatically from Let's Encrypt, and every request arriving
 * over plain http is redirected to https.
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
    // these reach back into the service layer, which collects the service managers
    @Lazy private val tenantsService: TenantsService,
    @Lazy private val servicesService: ServicesService,
    @Lazy private val domainsService: DomainsService,
    @Lazy private val deploymentService: DeploymentService,
    private val s3Properties: S3Properties,
    /** Directory the maintenance page is visible under *inside Caddy*. */
    @Value("\${caddy.error-pages-root:/srv/error-pages}")
    private val errorPagesRoot: String,
    /** File the access log is written to *inside Caddy*. */
    @Value("\${caddy.access-log-file:/var/log/caddy/access.log}")
    private val accessLogFile: String,
) {
    private val logger = KotlinLogging.logger {}

    val apiHost: String get() = "api.${baseConfiguration.rootDomain}"

    val s3Host: String get() = "s3.${baseConfiguration.rootDomain}"

    val idpHost: String get() = "idp.${baseConfiguration.rootDomain}"

    val consoleHost: String get() = "console.${baseConfiguration.rootDomain}"

    /** Where the bare root domain sends visitors; carries the scheme the hosts are served under. */
    val consoleUrl: String get() = "${baseConfiguration.scheme()}://$consoleHost"

    /** Address the CA registers the certificates under. */
    val acmeEmail: String get() = "info@${baseConfiguration.rootDomain}"

    /**
     * Address S3 clients (e.g. `hugo deploy`) use as their endpoint. It carries the
     * scheme the host is served under: a signed upload is not replayed against the
     * redirect an http endpoint would answer with, so it has to be https right away.
     */
    val s3Endpoint: String get() = "${baseConfiguration.scheme()}://$s3Host"

    /** Host name a page service is served under. */
    fun pageHost(
        tenantName: String,
        pageName: String,
    ) = "$pageName.$tenantName.${baseConfiguration.rootDomain}"

    /**
     * Directory the page's uploaded files live in, as seen by Caddy. The layout below
     * the root is the one the storage backend writes (see PageBucketPathResolver);
     * both views only differ in their root ([S3Properties.dataDirWeb] vs `dataDir`).
     */
    fun pageRoot(
        tenantResourceId: String,
        serviceResourceId: String,
    ) = "${s3Properties.dataDirWeb}/${ModelConstants.serviceS3DataDir(tenantResourceId, serviceResourceId)}/data"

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
            // logging sits next to apps rather than inside it, so updateApps does not
            // carry it and the access log would silently never be configured
            caddyManager.updateLogging(config)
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

            accessLog {
                file(
                    accessLogFile,
                    rollSizeMb = ACCESS_LOG_ROLL_SIZE_MB,
                    rollKeep = ACCESS_LOG_ROLL_KEEP,
                    rollKeepDays = ACCESS_LOG_ROLL_KEEP_DAYS,
                )
                // client addresses are personal data: truncating them as they are encoded
                // keeps full addresses off disk entirely, rather than scrubbing them later
                maskIpAddresses(ipv4Cidr = IP_LOG_MASK_V4, ipv6Cidr = IP_LOG_MASK_V6)
                // the s3 host answers presigned urls, which carry their credentials in the
                // query string — logging those verbatim would write working keys to disk
                deleteQueryParameters(*REDACTED_QUERY_PARAMETERS)
            }

            server("blcks") {
                enableAccessLog()

                if (baseConfiguration.sslDisable) {
                    // no certificate can be issued for a domain without public dns, and
                    // caddy would otherwise redirect every request to https
                    listen(":80")
                    disableAutomaticHttps()
                } else {
                    listen(":80", ":443")

                    // this server answers both ports, so caddy adds no redirects of its
                    // own: without this route the host routes below would serve plain
                    // http just as well as https. It comes first and is terminal, so
                    // nothing is ever served over http (the acme http challenge is
                    // answered by caddy before the routes and is not affected).
                    route {
                        protocol("http")
                        redirect("https://{http.request.host}{http.request.uri}")
                        terminal()
                    }
                }

                // no active health checks on the routes proxying to this application:
                // it pushes this config, so it is up, and a dial failure still routes
                // into the maintenance error page below
                route {
                    host(apiHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    reverseProxy(upstream())
                    terminal()
                }

                route {
                    host(s3Host)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    // the S3 API is mounted under /s3 in the application, but clients
                    // address buckets at the root of this host
                    rewrite("$S3_PATH_PREFIX{http.request.uri}")
                    reverseProxy(upstream())
                    terminal()
                }

                route {
                    host(idpHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    reverseProxy(hostAndPort(keycloakProperties.serverUrl), healthCheck = keycloakHealthCheck())
                    terminal()
                }

                route {
                    host(consoleHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    // the console is mounted under /console in the application, but
                    // browsers address it at the root of this host
                    rewrite("$CONSOLE_PATH{http.request.uri}")
                    reverseProxy(upstream())
                    terminal()
                }

                // nothing is served at the bare root domain, so it sends visitors to the
                // console. Temporary on purpose: a permanent redirect is cached by
                // browsers until it expires, which would keep sending people away from a
                // landing page put here later.
                route {
                    host(baseConfiguration.rootDomain)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    redirect(consoleUrl, statusCode = FOUND)
                    terminal()
                }

                pages.forEach { page ->
                    route {
                        host(pageHost(page.tenantName, page.pageName))
                        page.logFields.forEach { (key, value) -> logField(key, value) }
                        fileServer(root = pageRoot(page.tenantResourceId, page.serviceResourceId), indexNames = listOf("index.html"))
                        terminal()
                    }

                    // custom domains reach the same page, so they carry the same fields:
                    // the host name alone does not identify the resource behind them
                    page.domains.forEach { domain ->
                        route {
                            host(domain)
                            page.logFields.forEach { (key, value) -> logField(key, value) }
                            fileServer(
                                root = pageRoot(page.tenantResourceId, page.serviceResourceId),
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

        /** A temporary redirect, so it can be taken back without waiting out browser caches. */
        const val FOUND = 302

        /** Marks the records of the platform's own hosts, which belong to no tenant. */
        const val SCOPE_FIELD = "scope"

        const val PLATFORM_SCOPE = "platform"

        /**
         * Network parts kept of a client address: the rest is zeroed, which is enough to
         * tell requests apart geographically without identifying the visitor.
         */
        const val IP_LOG_MASK_V4 = 24
        const val IP_LOG_MASK_V6 = 56

        const val ACCESS_LOG_ROLL_SIZE_MB = 100
        const val ACCESS_LOG_ROLL_KEEP = 10
        const val ACCESS_LOG_ROLL_KEEP_DAYS = 7

        /** Query parameters carrying credentials, dropped before the uri is written. */
        val REDACTED_QUERY_PARAMETERS =
            arrayOf(
                "X-Amz-Signature",
                "X-Amz-Credential",
                "X-Amz-Security-Token",
                "token",
                "key",
                "sig",
            )
    }

    data class Page(
        val tenantName: String,
        val pageName: String,
        /** Names locate the page's host, ids its files on disk (see [pageRoot]). */
        val tenantResourceId: String,
        val serviceResourceId: String,
        val domains: List<String>,
        /** Identifies the page's records in the access log; see [logFields]. */
        val logFields: Map<String, String> = emptyMap(),
    )

    fun pages(): List<Page> {
        // one query for all of them: pages() runs on every reconcile, so a lookup per
        // page would scale the reconcile with the number of hosted pages
        val activeDeployments = deploymentService.listActive(adminPermissions()).associateBy { it.service.id }

        return tenantsService.list(adminPermissions()).flatMap { tenant ->
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)

            servicesService.listByType(tenant.id, PagesService.TYPE, permissions).map { service ->
                Page(
                    tenant.name.name,
                    service.name.name,
                    tenant.resourceId.id,
                    service.resourceId.id,
                    domainsService.listForService(service.id, permissions).map { it.name.name },
                    logFields(service, activeDeployments[service.id]),
                )
            }
        }
    }

    /**
     * Resource ids and names locating a page in the hierarchy, stamped onto every access
     * log record it produces so they can be attributed without resolving the host name.
     *
     * Tenant and service come from the service itself. Environment and deployment only
     * exist once the page has been rolled out — a page whose tenant has no default
     * environment is still served, and simply carries neither. The deployment is the one
     * active when the configuration was built, so it can trail a fresh rollout by up to
     * one reconcile interval.
     */
    private fun logFields(
        service: ServiceEntity,
        deployment: DeploymentEntity?,
    ): Map<String, String> =
        buildMap {
            put("tenant_resource_id", service.resourceGroup.tenant.resourceId.id)
            put("tenant_name", service.resourceGroup.tenant.name.name)
            put("service_resource_id", service.resourceId.id)
            put("service_name", service.name.name)

            deployment?.let {
                put("environment_resource_id", it.environment.resourceId.id)
                put("environment_name", it.environment.name.name)
                put("deployment_resource_id", it.resourceId.id)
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
