package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.caddy.CaddyException
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.CaddyRouteBuilder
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
 * Owns the Caddy configuration for the blcks hosts. Caddy serves one config document, so it is
 * rebuilt as a whole and pushed with `updateApps`. Unless `solidblocks.ssl-disable` is set, the
 * hosts are served over https with Let's Encrypt certificates.
 *
 * The routes of the platform's own hosts also send the security headers, which the hosts of a
 * tenant do not get (see [platformSecurityHeaders]).
 *
 * An unavailable Caddy is logged, not fatal: the backend stays usable on its own port, and local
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
     * Directory the platform's own static files are served from, as seen *inside Caddy*. The
     * `blcks_static` ansible role fills it and mounts it at the same path, thus the default is
     * what a deployed environment serves.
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

    val apiUrl: String get() = "${baseConfiguration.scheme()}://$apiHost"

    val idpUrl: String get() = "${baseConfiguration.scheme()}://$idpHost"

    val staticUrl: String get() = "${baseConfiguration.scheme()}://$staticHost"

    /**
     * What the console is allowed to load, and from where. It is built from the scheme and the
     * root domain of this environment, because the console addresses the other hosts of its own
     * environment by their absolute address (see the frontend's `environment.*.ts`).
     *
     * The console loads one third party, the Tawk.to chat widget, on every page. Its sources are
     * [TAWK_SOURCES]; everything else, the fonts and the images, are the console's own files.
     *
     * - `frame-ancestors 'self'`, not `'none'`: keycloak-js checks the session by loading the
     *   console's own `silent-check-sso.html` in a hidden iframe, which `'none'` refuses as well.
     * - `frame-src` and `connect-src` name the idp: keycloak-js probes for third party cookies in
     *   an iframe on the realm, and reads and refreshes the token over the token endpoint.
     * - `style-src 'unsafe-inline'`: angular writes the styles of a component into the document
     *   when it first renders the component. Only a nonce per response can replace this, which a
     *   static application cannot carry.
     */
    val consoleContentSecurityPolicy: String
        get() =
            listOf(
                "default-src 'self'",
                "base-uri 'self'",
                "object-src 'none'",
                "frame-ancestors 'self'",
                "script-src 'self' ${TAWK_SOURCES.script}",
                "style-src 'self' 'unsafe-inline' ${TAWK_SOURCES.style}",
                "img-src 'self' data: blob: ${TAWK_SOURCES.img}",
                "font-src 'self' ${TAWK_SOURCES.font}",
                "media-src 'self' ${TAWK_SOURCES.media}",
                "connect-src 'self' $apiUrl $idpUrl $staticUrl ${TAWK_SOURCES.connect}",
                "frame-src 'self' $idpUrl ${TAWK_SOURCES.frame}",
                "form-action 'self' $idpUrl",
            ).joinToString("; ")

    val acmeEmail: String get() = "info@${baseConfiguration.rootDomain}"

    /** A signed upload is not replayed against an http redirect, so this carries https already. */
    val s3Endpoint: String get() = "${baseConfiguration.scheme()}://$s3Host"

    fun pageHost(
        tenantName: String,
        pageName: String,
    ) = "$pageName.$tenantName.${baseConfiguration.rootDomain}"

    /**
     * Directory the page's uploaded files live in, as seen by Caddy. The layout below the root is
     * what the storage backend writes (see PageBucketPathResolver); only the root differs
     * ([S3Properties.dataDirWeb] vs `dataDir`), so it is the only parameter.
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
     * Periodic self-healing push: covers caddy not yet up during [reconcileOnStartup], and a
     * restarted caddy, which boots from its default Caddyfile. The push is idempotent; logging
     * reports changes only.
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
            // logging sits beside apps, so updateApps does not carry it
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
            // expected while caddy starts; only the first failure warns, the reconcile retries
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
                // client addresses are personal data; truncated as they are encoded, so a full
                // address never reaches the disk
                maskIpAddresses(ipv4Cidr = IP_LOG_MASK_V4, ipv6Cidr = IP_LOG_MASK_V6)
                // presigned urls carry their secret in the query string
                deleteQueryParameters(*REDACTED_QUERY_PARAMETERS)
            }

            server("blcks") {
                enableAccessLog()

                if (baseConfiguration.sslDisable) {
                    // no certificate without public dns, and caddy would redirect to https
                    listen(":80")
                    disableAutomaticHttps()
                } else {
                    listen(":80", ":443")

                    // this server answers both ports, so caddy adds no redirect of its own.
                    // First and terminal, so nothing is served over http. Caddy answers the acme
                    // http challenge before the routes, so it is not affected.
                    route {
                        protocol("http")
                        redirect("https://{http.request.host}{http.request.uri}")
                        terminal()
                    }
                }

                // Nothing is served at the bare api host, so it lands on the swagger ui, which
                // documents what the host does serve. The spec and the ui are reached under their
                // own paths by the route below; only the root is redirected.
                //
                // First and terminal, so it is answered before that route. Temporary, like the
                // redirect of the root domain, so it can be taken back without waiting out
                // browser caches.
                route {
                    host(apiHost)
                    path(ROOT_PATH)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders()
                    redirect("$apiUrl$SWAGGER_UI_PATH", statusCode = FOUND)
                    terminal()
                }

                // no active health checks: this application pushes the config, so it is up, and
                // a dial failure still routes into the maintenance page below
                route {
                    host(apiHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders()
                    reverseProxy(upstream())
                    terminal()
                }

                route {
                    host(s3Host)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders()
                    // the S3 API is under /s3, but clients address buckets at the host root
                    rewrite("$S3_PATH_PREFIX{http.request.uri}")
                    reverseProxy(upstream())
                    terminal()
                }

                // Keycloak's administrative surface is not served to the internet: the admin
                // console, the admin rest api, and the master realm the admin account lives in.
                //
                // First and terminal, so it is answered before the proxy route below. The realms
                // the platform uses are untouched; the controller reaches keycloak on the
                // container network. The terraform config stack uses an ssh tunnel instead - see
                // `mise env:dev:keycloak:tunnel`.
                route {
                    host(idpHost)
                    path(*KEYCLOAK_ADMIN_PATHS)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    strictTransportSecurity()
                    // an error rather than a response, so the forbidden page below answers it
                    error(FORBIDDEN)
                    terminal()
                }

                // only the transport declaration is added here: keycloak sends the other headers
                // itself, and means them - its `no-referrer` keeps an authorization code out of
                // the referrer, and its content security policy is a setting of the realm
                route {
                    host(idpHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    strictTransportSecurity()
                    reverseProxy(hostAndPort(keycloakProperties.serverUrl), healthCheck = keycloakHealthCheck())
                    terminal()
                }

                route {
                    host(consoleHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders(
                        frameOptions = FRAME_OPTIONS_SAME_ORIGIN,
                        contentSecurityPolicy = consoleContentSecurityPolicy,
                        permissionsPolicy = CONSOLE_PERMISSIONS_POLICY,
                    )
                    // the console is under /console, but browsers address it at the host root
                    rewrite("$CONSOLE_PATH{http.request.uri}")
                    reverseProxy(upstream())
                    terminal()
                }

                // the platform's own static files. Files only: an empty index name list and no
                // `browse`, so anything but an existing file answers 404.
                route {
                    host(staticHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders()
                    fileServer(root = staticDir, indexNames = emptyList())
                    terminal()
                }

                // nothing is served at the bare root domain, so it redirects to the console.
                // Temporary, because browsers cache a permanent redirect past a later change.
                route {
                    host(baseConfiguration.rootDomain)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders()
                    redirect(consoleUrl, statusCode = FOUND)
                    terminal()
                }

                pages.forEach { page ->
                    // A domain below the root domain is never routed: it would put a tenant's
                    // content under a name of the platform or of another tenant. DomainService
                    // refuses such a domain; this holds for a row that predates the refusal.
                    val domains = page.domains.filterNot { baseConfiguration.isPlatformDomain(it) }

                    // the page host serves the default environment; the others are reached
                    // through the domains assigned to them
                    val hosts =
                        if (page.default) {
                            listOf(pageHost(page.tenantName, page.pageName)) + domains
                        } else {
                            domains
                        }

                    // one route per host, all with the same fields: a host name alone does not
                    // identify the page and environment behind it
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
                                // a domain is assigned before the first deployment, so the name
                                // resolves while there is nothing to serve
                                rewrite("/maintenance.html")
                                fileServer(root = errorPagesRoot, statusCode = 503)
                            }
                            terminal()
                        }
                    }
                }

                // an unreachable upstream surfaces as a proxy error and gets the maintenance
                // page; a missing file and a refused path get a themed page of their own. A
                // response an upstream wrote, such as an api 404, is not an error and passes as it
                // is; other statuses keep caddy's default handling
                errors {
                    route {
                        expression("{http.error.status_code} in [502, 503, 504]")
                        rewrite("/maintenance.html")
                        fileServer(root = errorPagesRoot, statusCode = 503)
                        terminal()
                    }
                    route {
                        expression("{http.error.status_code} == $NOT_FOUND")
                        rewrite("/not-found.html")
                        fileServer(root = errorPagesRoot, statusCode = NOT_FOUND)
                        terminal()
                    }
                    route {
                        expression("{http.error.status_code} == $FORBIDDEN")
                        rewrite("/forbidden.html")
                        fileServer(root = errorPagesRoot, statusCode = FORBIDDEN)
                        terminal()
                    }
                }
            }
        }

    /**
     * Declares that this host is served over https alone, for as long as [HSTS_MAX_AGE_SECONDS].
     * A browser that has read this answers every later plain http address of the host over https
     * on its own, so a first request cannot be read or redirected on the way.
     *
     * Not sent when ssl is disabled: there is no https to point a browser at, and a browser
     * ignores the header on a plain http response anyway.
     *
     * The declaration covers the names below the host as well, which have no content of their
     * own. It does not ask for preloading: a preloaded root domain is hard to take back.
     */
    private fun CaddyRouteBuilder.strictTransportSecurity() {
        if (!baseConfiguration.sslDisable) {
            responseHeader(STRICT_TRANSPORT_SECURITY, HSTS_VALUE)
        }
    }

    /**
     * The headers of a host of the platform. The hosts of a tenant are not covered: the content is
     * the tenant's, and a custom domain of theirs can be moved away from the platform.
     *
     * [frameOptions] refuses framing for the browsers that read no [CONTENT_SECURITY_POLICY];
     * where a policy is given, its `frame-ancestors` says the same and is what a current browser
     * reads.
     */
    private fun CaddyRouteBuilder.platformSecurityHeaders(
        frameOptions: String = FRAME_OPTIONS_DENY,
        contentSecurityPolicy: String? = null,
        permissionsPolicy: String? = null,
    ) {
        strictTransportSecurity()
        // an address of the platform is not handed to a third party, and never as a whole
        responseHeader(REFERRER_POLICY, REFERRER_POLICY_VALUE)
        responseHeader(CONTENT_TYPE_OPTIONS, CONTENT_TYPE_OPTIONS_VALUE)
        responseHeader(FRAME_OPTIONS, frameOptions)
        contentSecurityPolicy?.let { responseHeader(CONTENT_SECURITY_POLICY, it) }
        permissionsPolicy?.let { responseHeader(PERMISSIONS_POLICY, it) }
    }

    /**
     * With KC_HEALTH_ENABLED keycloak serves readiness on its management port. An unready keycloak
     * is unhealthy, so idp requests fail fast into the maintenance route.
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

        /** Matches the bare host and nothing below it. */
        const val ROOT_PATH = "/"

        /** The swagger ui, `springdoc.swagger-ui.path` in application.yml. */
        const val SWAGGER_UI_PATH = "/swagger-ui.html"

        /** A temporary redirect, so it can be taken back without waiting out browser caches. */
        const val FOUND = 302

        /** Refused rather than 404: the path exists, and this says it is not served here. */
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404

        /**
         * The paths of keycloak's administrative surface, refused on the idp host: the admin
         * console and rest api, and the master realm the admin account lives in with its token
         * endpoint. Each prefix is listed bare and with a wildcard, because caddy matches a path
         * exactly. The blcks realm is not affected.
         */
        val KEYCLOAK_ADMIN_PATHS = arrayOf("/admin", "/admin/*", "/realms/master", "/realms/master/*")

        const val STRICT_TRANSPORT_SECURITY = "Strict-Transport-Security"

        const val REFERRER_POLICY = "Referrer-Policy"

        const val CONTENT_TYPE_OPTIONS = "X-Content-Type-Options"

        const val FRAME_OPTIONS = "X-Frame-Options"

        const val CONTENT_SECURITY_POLICY = "Content-Security-Policy"

        /**
         * What the Tawk.to chat widget loads, per directive, as Tawk documents it for a content
         * security policy. The websocket goes to a numbered host (`wss://vsb81.tawk.to`), hence the
         * wildcard; the image and font hosts serve avatars, attachments, emoji and the widget's font.
         */
        val TAWK_SOURCES =
            TawkSources(
                script = "https://*.tawk.to https://cdn.jsdelivr.net",
                style = "https://*.tawk.to https://fonts.googleapis.com",
                img = "https://*.tawk.to https://cdn.jsdelivr.net https://tawk.link https://s3.amazonaws.com",
                font = "https://*.tawk.to https://fonts.gstatic.com",
                media = "https://*.tawk.to",
                connect = "https://*.tawk.to wss://*.tawk.to",
                frame = "https://*.tawk.to",
            )

        const val PERMISSIONS_POLICY = "Permissions-Policy"

        /** One year, the shortest age the preload lists accept, and a common one. */
        const val HSTS_MAX_AGE_SECONDS = 31536000

        /** Without `preload`: a preloaded root domain is hard to take back. */
        const val HSTS_VALUE = "max-age=$HSTS_MAX_AGE_SECONDS; includeSubDomains"

        /**
         * Sends the origin, and only the origin, to another site, and nothing at all to a site
         * that is not served over https. A request inside the site keeps the full address.
         */
        const val REFERRER_POLICY_VALUE = "strict-origin-when-cross-origin"

        /** Answers what the content type says it is, whatever the content looks like. */
        const val CONTENT_TYPE_OPTIONS_VALUE = "nosniff"

        const val FRAME_OPTIONS_DENY = "DENY"

        /**
         * The console frames itself: keycloak-js checks the session by loading the console's own
         * `silent-check-sso.html` in a hidden iframe.
         */
        const val FRAME_OPTIONS_SAME_ORIGIN = "SAMEORIGIN"

        /** The browser features the console does not use, switched off for every origin. */
        const val CONSOLE_PERMISSIONS_POLICY =
            "camera=(), microphone=(), geolocation=(), payment=(), usb=(), display-capture=()"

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
     * One page as one environment serves it. A page runs in more than one environment, each with
     * its own content and domains, so a route is built from the entry, not the service.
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
         * Whether the environment runs the page. A domain is assigned before the first
         * deployment, so a host with nothing behind it answers with the maintenance page.
         */
        val deployed: Boolean,
        val logFields: Map<String, String> = emptyMap(),
    )

    /**
     * An entry per page and environment that has something to serve: one the page is deployed in,
     * one a domain is assigned to, and the tenant's default environment.
     */
    fun pages(): List<Page> {
        // one read each for the whole estate, indexed here: pages() runs on every reconcile, so
        // nothing is read per tenant or per page
        val permissions = adminPermissions()
        val activeDeployments =
            deploymentService
                .listActive(permissions)
                .groupBy { it.service.id }
                .mapValues { (_, deployments) -> deployments.associateBy { it.environment.id } }
        val environments = environmentService.listActive(permissions).groupBy { it.tenant.id }
        val services = serviceService.listByType(PagesService.TYPE, permissions).groupBy { it.resourceGroup.tenant.id }
        // the names of the assigned domains, by service and then by environment. A pending domain
        // is never routed: nothing proves its tenant controls the name. PagesService refuses the
        // assignment; this holds for a row assigned before verification existed.
        val domains =
            domainService
                .listAssigned(permissions)
                .filter { it.isVerified }
                .mapNotNull { domain -> domain.assignment?.let { Triple(it.service.id, it.environment.id, domain.name.name) } }
                .groupBy({ it.first }, { it.second to it.third })
                .mapValues { (_, assigned) -> assigned.groupBy({ it.first }, { it.second }) }

        return tenantService.list(permissions).flatMap { tenant ->
            val tenantEnvironments = environments[tenant.id].orEmpty()

            services[tenant.id].orEmpty().flatMap { service ->
                val deployments = activeDeployments[service.id].orEmpty()
                val serviceDomains = domains[service.id].orEmpty()

                tenantEnvironments
                    .filter { it.publicDefault || it.id in deployments || it.id in serviceDomains }
                    .map { environment ->
                        Page(
                            tenant.name.name,
                            service.name.name,
                            environment.name.name,
                            tenant.resourceId,
                            environment.resourceId,
                            service.resourceId,
                            serviceDomains[environment.id].orEmpty(),
                            default = environment.publicDefault,
                            deployed = environment.id in deployments,
                            logFields = logFields(service, environment, deployments[environment.id]),
                        )
                    }
            }
        }
    }

    /**
     * Stamped onto every access log record of the page, so it is attributed without resolving the
     * host name. The environment is always known; the deployment exists only once the page is
     * deployed there, and is the one active when the configuration was built - so it can trail a
     * new deployment by up to one reconcile interval.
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

/** The sources of one third party, per content security policy directive. */
data class TawkSources(
    val script: String,
    val style: String,
    val img: String,
    val font: String,
    val media: String,
    val connect: String,
    val frame: String,
)
