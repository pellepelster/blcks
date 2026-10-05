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

@Component
class CaddyProxyManager(
    private val caddyManager: CaddyManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val addressesConfiguration: SolidblocksAddressesConfiguration,
    private val environment: Environment,
    private val keycloakProperties: KeycloakProperties,
    @Lazy private val tenantService: TenantService,
    @Lazy private val serviceService: ServiceService,
    @Lazy private val domainService: DomainService,
    @Lazy private val deploymentService: DeploymentService,
    @Lazy private val environmentService: EnvironmentService,
    private val s3Properties: S3Properties,
    @Value("\${caddy.error-pages-root:/srv/error-pages}")
    private val errorPagesRoot: String,
    @Value("\${caddy.access-log-file:/var/log/caddy/access.log}")
    private val accessLogFile: String,
    @Value("\${solidblocks.static-dir:/storage/volume/data/static}")
    private val staticDir: String,
) {
    private val logger = KotlinLogging.logger {}

    val apiHost: String get() = "api.${baseConfiguration.rootDomain}"

    val s3Host: String get() = "s3.${baseConfiguration.rootDomain}"

    val idpHost: String get() = "idp.${baseConfiguration.rootDomain}"

    val consoleHost: String get() = "console.${baseConfiguration.rootDomain}"

    val staticHost: String get() = "static.${baseConfiguration.rootDomain}"

    val consoleUrl: String get() = "${baseConfiguration.scheme()}://$consoleHost"

    val apiUrl: String get() = "${baseConfiguration.scheme()}://$apiHost"

    val idpUrl: String get() = "${baseConfiguration.scheme()}://$idpHost"

    val staticUrl: String get() = "${baseConfiguration.scheme()}://$staticHost"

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

    val s3Endpoint: String get() = "${baseConfiguration.scheme()}://$s3Host"

    fun pageHost(
        tenantName: String,
        pageName: String,
    ) = "$pageName.$tenantName.${baseConfiguration.rootDomain}"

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
        if (event.applicationContext !is WebServerApplicationContext) {
            return
        }

        reconcile()
    }

    @Scheduled(
        initialDelayString = "\${caddy.reconcile-interval-seconds:30}",
        fixedDelayString = "\${caddy.reconcile-interval-seconds:30}",
        timeUnit = TimeUnit.SECONDS,
    )
    fun reconcilePeriodically() = reconcile()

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
                maskIpAddresses(ipv4Cidr = IP_LOG_MASK_V4, ipv6Cidr = IP_LOG_MASK_V6)
                deleteQueryParameters(*REDACTED_QUERY_PARAMETERS)
            }

            server("blcks") {
                enableAccessLog()

                if (baseConfiguration.sslDisable) {
                    listen(":80")
                    disableAutomaticHttps()
                } else {
                    listen(":80", ":443")

                    route {
                        protocol("http")
                        redirect("https://{http.request.host}{http.request.uri}")
                        terminal()
                    }
                }

                route {
                    host(apiHost)
                    path(ROOT_PATH)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders()
                    redirect("$apiUrl$SWAGGER_UI_PATH", statusCode = FOUND)
                    terminal()
                }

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
                    rewrite("$S3_PATH_PREFIX{http.request.uri}")
                    reverseProxy(upstream())
                    terminal()
                }

                route {
                    host(idpHost)
                    path(*KEYCLOAK_ADMIN_PATHS)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    strictTransportSecurity()
                    error(FORBIDDEN)
                    terminal()
                }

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
                    rewrite("$CONSOLE_PATH{http.request.uri}")
                    reverseProxy(upstream())
                    terminal()
                }

                route {
                    host(staticHost)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders()
                    fileServer(root = staticDir, indexNames = emptyList())
                    terminal()
                }

                route {
                    host(baseConfiguration.rootDomain)
                    logField(SCOPE_FIELD, PLATFORM_SCOPE)
                    platformSecurityHeaders()
                    redirect(consoleUrl, statusCode = FOUND)
                    terminal()
                }

                pages.forEach { page ->
                    val domains = page.domains.filterNot { baseConfiguration.isPlatformDomain(it) }

                    val hosts =
                        if (page.default) {
                            listOf(pageHost(page.tenantName, page.pageName)) + domains
                        } else {
                            domains
                        }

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
                                rewrite("/maintenance.html")
                                fileServer(root = errorPagesRoot, statusCode = 503)
                            }
                            terminal()
                        }
                    }
                }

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

    private fun CaddyRouteBuilder.strictTransportSecurity() {
        if (!baseConfiguration.sslDisable) {
            responseHeader(STRICT_TRANSPORT_SECURITY, HSTS_VALUE)
        }
    }

    private fun CaddyRouteBuilder.platformSecurityHeaders(
        frameOptions: String = FRAME_OPTIONS_DENY,
        contentSecurityPolicy: String? = null,
        permissionsPolicy: String? = null,
    ) {
        strictTransportSecurity()
        responseHeader(REFERRER_POLICY, REFERRER_POLICY_VALUE)
        responseHeader(CONTENT_TYPE_OPTIONS, CONTENT_TYPE_OPTIONS_VALUE)
        responseHeader(FRAME_OPTIONS, frameOptions)
        contentSecurityPolicy?.let { responseHeader(CONTENT_SECURITY_POLICY, it) }
        permissionsPolicy?.let { responseHeader(PERMISSIONS_POLICY, it) }
    }

    private fun keycloakHealthCheck() =
        CaddyActiveHealthCheck(
            uri = "/health/ready",
            port = KEYCLOAK_MANAGEMENT_PORT,
            interval = "10s",
            timeout = "3s",
            expectStatus = 200,
        )

    companion object {
        const val KEYCLOAK_MANAGEMENT_PORT = 9000

        const val S3_PATH_PREFIX = "/s3"

        const val CONSOLE_PATH = "/console"

        const val ROOT_PATH = "/"

        const val SWAGGER_UI_PATH = "/swagger-ui.html"

        const val FOUND = 302

        const val FORBIDDEN = 403
        const val NOT_FOUND = 404

        val KEYCLOAK_ADMIN_PATHS = arrayOf("/admin", "/admin/*", "/realms/master", "/realms/master/*")

        const val STRICT_TRANSPORT_SECURITY = "Strict-Transport-Security"

        const val REFERRER_POLICY = "Referrer-Policy"

        const val CONTENT_TYPE_OPTIONS = "X-Content-Type-Options"

        const val FRAME_OPTIONS = "X-Frame-Options"

        const val CONTENT_SECURITY_POLICY = "Content-Security-Policy"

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

        const val HSTS_MAX_AGE_SECONDS = 31536000

        const val HSTS_VALUE = "max-age=$HSTS_MAX_AGE_SECONDS; includeSubDomains"

        const val REFERRER_POLICY_VALUE = "strict-origin-when-cross-origin"

        const val CONTENT_TYPE_OPTIONS_VALUE = "nosniff"

        const val FRAME_OPTIONS_DENY = "DENY"

        const val FRAME_OPTIONS_SAME_ORIGIN = "SAMEORIGIN"

        const val CONSOLE_PERMISSIONS_POLICY =
            "camera=(), microphone=(), geolocation=(), payment=(), usb=(), display-capture=()"

        const val SCOPE_FIELD = "scope"

        const val PLATFORM_SCOPE = "platform"

        const val IP_LOG_MASK_V4 = 24
        const val IP_LOG_MASK_V6 = 56

        const val ACCESS_LOG_ROLL_SIZE_MB = 100
        const val ACCESS_LOG_ROLL_KEEP = 10
        const val ACCESS_LOG_ROLL_KEEP_DAYS = 7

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
        val environmentName: String,
        val tenantResourceId: TenantResourceId,
        val environmentResourceId: EnvironmentResourceId,
        val serviceResourceId: ServiceResourceId,
        val domains: List<String>,
        val default: Boolean,
        val deployed: Boolean,
        val logFields: Map<String, String> = emptyMap(),
    )

    fun pages(): List<Page> {
        val permissions = adminPermissions()
        val activeDeployments =
            deploymentService
                .listActive(permissions)
                .groupBy { it.service.id }
                .mapValues { (_, deployments) -> deployments.associateBy { it.environment.id } }
        val environments = environmentService.listActive(permissions).groupBy { it.tenant.id }
        val services = serviceService.listByType(PagesService.TYPE, permissions).groupBy { it.resourceGroup.tenant.id }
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

data class TawkSources(
    val script: String,
    val style: String,
    val img: String,
    val font: String,
    val media: String,
    val connect: String,
    val frame: String,
)
