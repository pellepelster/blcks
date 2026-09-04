package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.caddy.CaddyException
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.caddyConfig
import de.solidblocks.caddy.model.CaddyActiveHealthCheck
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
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
 * Owns the Caddy configuration for the blcks hosts. Caddy serves one config document, so it is always
 * rebuilt as a whole and pushed with `updateApps`. Unless `solidblocks.ssl-disable` is set the hosts
 * are served over https with certificates obtained from Let's Encrypt.
 *
 * Caddy being unavailable is logged, not fatal: the backend stays usable on its own port, and local
 * development may run without the Caddy container.
 */
@Component
class CaddyProxyManager(
    private val caddyManager: CaddyManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val addressesConfiguration: SolidblocksAddressesConfiguration,
    private val environment: Environment,
    private val keycloakProperties: KeycloakProperties,
    // these reach back into the service layer, which collects the service managers
    @Lazy private val tenantService: TenantService,
    @Lazy private val serviceService: ServiceService,
    @Lazy private val domainService: DomainService,
    @Lazy private val deploymentService: DeploymentService,
    @Lazy private val environmentService: EnvironmentService,
    private val s3Properties: S3Properties,
    /** Directory the maintenance page is visible under *inside Caddy*. */
    @Value("\${caddy.error-pages-root:/srv/error-pages}")
    private val errorPagesRoot: String,
    /** File the access log is written to *inside Caddy*. */
    @Value("\${caddy.access-log-file:/var/log/caddy/access.log}")
    private val accessLogFile: String,
    /**
     * Directory the platform's own static files are served from, as seen *inside Caddy*. An
     * environment fills it with the `blcks_static` ansible role and mounts it into the Caddy
     * container at the same path, so the default is what a deployed environment serves (see
     * doc/architecture/STORAGE.md).
     */
    @Value("\${solidblocks.static-dir:/storage/volume/data/static}")
    private val staticDir: String,
) {
    private val logger = KotlinLogging.logger {}

    val apiHost: String get() = "api.${baseConfiguration.rootDomain}"

    val s3Host: String get() = "s3.${baseConfiguration.rootDomain}"

    val idpHost: String get() = "idp.${baseConfiguration.rootDomain}"

    val consoleHost: String get() = "console.${baseConfiguration.rootDomain}"

    /** Host the files in `staticDir` are served under: the platform's own assets, not a tenant's. */
    val staticHost: String get() = "static.${baseConfiguration.rootDomain}"

    val consoleUrl: String get() = "${baseConfiguration.scheme()}://$consoleHost"

    val acmeEmail: String get() = "info@${baseConfiguration.rootDomain}"

    /**
     * A signed upload is not replayed against the redirect an http endpoint would answer with, so this
     * has to carry https right away.
     */
    val s3Endpoint: String get() = "${baseConfiguration.scheme()}://$s3Host"

    fun pageHost(
        tenantName: String,
        pageName: String,
    ) = "$pageName.$tenantName.${baseConfiguration.rootDomain}"

    /**
     * Directory the page's uploaded files live in, as seen by Caddy. The layout below the root
     * is the one the storage backend writes (see PageBucketPathResolver); both views only differ
     * in their root ([S3Properties.dataDirWeb] vs `dataDir`), which is why the root is the only
     * thing passed in here.
     */
    fun pageRoot(
        tenantResourceId: TenantResourceId,
        environmentResourceId: EnvironmentResourceId,
        serviceResourceId: ServiceResourceId,
    ) = ModelConstants.pageDataDir(
        s3Properties.dataDirWeb,
        tenantResourceId,
        environmentResourceId,
        serviceResourceId,
    )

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
                // query string - logging those verbatim would write working keys to disk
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

                // Keycloak's administrative surface is not served to the internet: the admin
                // console and rest api, and the master realm the admin account lives in. Whoever
                // holds the admin password would otherwise administer every realm from anywhere,
                // and the login form is an online target for guessing it.
                //
                // First and terminal, so it is answered before the proxy route below. The realms
                // the platform actually uses are untouched: the console and the cli log in through
                // `realms/blcks`, and the controller reaches keycloak on the container network
                // rather than through this host at all.
                //
                // The one caller that needs what this blocks is the terraform config stack, which
                // manages the realm and its clients. It reaches keycloak through an ssh tunnel to
                // this machine instead - see `mise env:dev:keycloak:tunnel`.
                route {
                    host(idpHost)
                    path(*KEYCLOAK_ADMIN_PATHS)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    respond(FORBIDDEN)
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

                // the platform's own static files. Files only: an empty index name list stops
                // caddy from answering a directory with an index document, and without `browse`
                // it lists no directory either, so anything but an existing file answers 404.
                route {
                    host(staticHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    fileServer(root = staticDir, indexNames = emptyList())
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
                    // the page host serves the tenant's default environment; every other
                    // environment is reached through the domains assigned to it
                    val hosts =
                        if (page.default) {
                            listOf(pageHost(page.tenantName, page.pageName)) + page.domains
                        } else {
                            page.domains
                        }

                    // one route per host, all carrying the same fields: the host name alone
                    // does not identify the page and environment behind it
                    hosts.forEach { name ->
                        route {
                            host(name)
                            page.logFields.forEach { (key, value) -> logField(key, value) }
                            if (page.deployed) {
                                fileServer(
                                    root =
                                        pageRoot(
                                            page.tenantResourceId,
                                            page.environmentResourceId,
                                            page.serviceResourceId,
                                        ),
                                    indexNames = listOf("index.html"),
                                )
                            } else {
                                // a domain is assigned before the first rollout, so the name
                                // resolves and its certificate is issued while there is still
                                // nothing to serve
                                rewrite("/maintenance.html")
                                fileServer(root = errorPagesRoot, statusCode = 503)
                            }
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
     * With KC_HEALTH_ENABLED keycloak serves readiness on its management port. An unready keycloak is
     * marked unhealthy, so idp requests fail fast into the maintenance error route.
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

        const val S3_PATH_PREFIX = "/s3"

        const val CONSOLE_PATH = "/console"

        /** A temporary redirect, so it can be taken back without waiting out browser caches. */
        const val FOUND = 302

        /** Refused rather than 404: the path exists, and this says it is not served here. */
        const val FORBIDDEN = 403

        /**
         * The paths of keycloak's administrative surface, refused on the idp host.
         *
         * The admin prefix and everything below it is the admin console and the admin rest api.
         * The master realm prefix is the realm the admin account lives in, so its token endpoint -
         * the one a password grant for that account goes through - and its account console are
         * refused with it. Each prefix is listed twice, bare and with a wildcard, because caddy
         * matches a path exactly.
         *
         * The realms the platform serves are not affected: the blcks realm keeps answering logins,
         * tokens and the jwks the api validates against.
         */
        val KEYCLOAK_ADMIN_PATHS = arrayOf("/admin", "/admin/*", "/realms/master", "/realms/master/*")

        /** Marks the records of the platform's own hosts, which belong to no tenant. */
        const val SCOPE_FIELD = "scope"

        const val PLATFORM_SCOPE = "platform"

        /** Network parts kept of a client address; the rest is zeroed. */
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

    /**
     * One page as one environment serves it. A page runs in more than one environment, each
     * with its own content and its own domains, so the entry - not the service - is what a
     * route is built from.
     */
    data class Page(
        val tenantName: String,
        val pageName: String,
        val environmentName: String,
        /** Names locate the page's host, ids its files on disk (see [pageRoot]). */
        val tenantResourceId: TenantResourceId,
        val environmentResourceId: EnvironmentResourceId,
        val serviceResourceId: ServiceResourceId,
        val domains: List<String>,
        /** Whether the tenant's default environment, whose content the page host serves. */
        val default: Boolean,
        /**
         * Whether the environment runs the page. An assignment is made before the first
         * rollout, so a host can exist with nothing behind it yet; it then answers with the
         * maintenance page rather than with a directory that was never written.
         */
        val deployed: Boolean,
        val logFields: Map<String, String> = emptyMap(),
    )

    /**
     * An entry per page and environment that has something to serve: one the page is deployed
     * in, one a domain is assigned to, and the tenant's default environment, which is where the
     * page host points.
     */
    fun pages(): List<Page> {
        // one query for all of them: pages() runs on every reconcile, so a lookup per
        // page would scale the reconcile with the number of hosted pages
        val activeDeployments =
            deploymentService
                .listActive(adminPermissions())
                .groupBy { it.service.id }
                .mapValues { (_, deployments) -> deployments.associateBy { it.environment.id } }

        return tenantService.list(adminPermissions()).flatMap { tenant ->
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)
            val environments = environmentService.list(tenant.id, permissions)

            serviceService.listByType(tenant.id, PagesService.TYPE, permissions).flatMap { service ->
                val deployments = activeDeployments[service.id].orEmpty()
                val domains =
                    domainService
                        .listForService(service.id, permissions)
                        .mapNotNull { domain -> domain.assignment?.let { it.environment.id to domain.name.name } }
                        .groupBy({ it.first }, { it.second })

                environments
                    .filter { it.publicDefault || it.id in deployments || it.id in domains }
                    .map { environment ->
                        Page(
                            tenant.name.name,
                            service.name.name,
                            environment.name.name,
                            tenant.resourceId,
                            environment.resourceId,
                            service.resourceId,
                            domains[environment.id].orEmpty(),
                            default = environment.publicDefault,
                            deployed = environment.id in deployments,
                            logFields = logFields(service, environment, deployments[environment.id]),
                        )
                    }
            }
        }
    }

    /**
     * Stamped onto every access log record the page produces so they can be attributed without
     * resolving the host name. The environment is always known - it is what the entry is - while
     * the deployment only exists once the page has been rolled out there. The deployment is the
     * one active when the configuration was built, so it can trail a fresh rollout by up to one
     * reconcile interval.
     */
    private fun logFields(
        service: ServiceEntity,
        environment: EnvironmentEntity,
        deployment: DeploymentEntity?,
    ): Map<String, String> =
        buildMap {
            put("tenant_resource_id", service.resourceGroup.tenant.resourceId.id)
            put("tenant_name", service.resourceGroup.tenant.name.name)
            put("service_resource_id", service.resourceId.id)
            put("service_name", service.name.name)
            put("environment_resource_id", environment.resourceId.id)
            put("environment_name", environment.name.name)

            deployment?.let { put("deployment_resource_id", it.resourceId.id) }
        }

    private fun upstream(): String = hostAndPort(addressesConfiguration.localAddress)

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
