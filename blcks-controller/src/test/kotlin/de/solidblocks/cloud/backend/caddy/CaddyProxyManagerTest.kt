package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.model.CaddyConfig
import de.solidblocks.caddy.model.CaddyError
import de.solidblocks.caddy.model.CaddyFileServer
import de.solidblocks.caddy.model.CaddyHeaders
import de.solidblocks.caddy.model.CaddyLogAppend
import de.solidblocks.caddy.model.CaddyReverseProxy
import de.solidblocks.caddy.model.CaddyRewrite
import de.solidblocks.caddy.model.CaddyRoute
import de.solidblocks.caddy.model.CaddyServer
import de.solidblocks.caddy.model.CaddyStaticResponse
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager.Page
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.TestEntities
import de.solidblocks.cloud.controller.testsupport.anyArg
import de.solidblocks.cloud.model.domains.DomainAssignment
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.keycloak.KeycloakProperties
import de.solidblocks.s3.S3Properties
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.maps.shouldContainAll
import io.kotest.matchers.maps.shouldNotContainKey
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.reset
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.mock.env.MockEnvironment
import java.util.UUID

class CaddyProxyManagerTest {
    private val tenantService: TenantService = mock(TenantService::class.java)
    private val serviceService: ServiceService = mock(ServiceService::class.java)
    private val domainService: DomainService = mock(DomainService::class.java)
    private val deploymentService: DeploymentService = mock(DeploymentService::class.java)
    private val environmentService: EnvironmentService = mock(EnvironmentService::class.java)

    private fun manager(
        sslDisable: Boolean = false,
        caddyManager: CaddyManager = mock(CaddyManager::class.java),
    ) = CaddyProxyManager(
        caddyManager,
        SolidblocksBaseConfiguration(
            rootDomain = "example.com",
            sslDisable = sslDisable,
        ),
        SolidblocksAddressesConfiguration(
            localAddress = "http://backend.example.internal:9090",
        ),
        MockEnvironment(),
        KeycloakProperties(
            serverUrl = "http://keycloak.example.internal:8081",
            realm = "blcks",
            clientId = "blcks-frontend",
            appRedirectUri = "http://localhost:4200",
            admin = KeycloakProperties.Admin("master", "admin-cli", "admin", "admin"),
        ),
        tenantService,
        serviceService,
        domainService,
        deploymentService,
        environmentService,
        S3Properties(dataDir = "/srv/pages"),
        "/srv/error-pages",
        "/var/log/caddy/access.log",
        "/srv/static",
    )

    private val manager = manager()

    private fun routes(pages: List<Page>) = server(manager.config(pages))

    /** The idp route that proxies to keycloak; the one that refuses the admin paths matches on a path. */
    private fun idpProxyRoute() =
        routes(emptyList()).routes.single {
            it.match?.single()?.host == listOf("idp.example.com") && it.match?.single()?.path == null
        }

    private fun idpAdminRoute() =
        routes(emptyList()).routes.single {
            it.match?.single()?.host == listOf("idp.example.com") && it.match?.single()?.path != null
        }

    /** The api route that proxies to the controller; the one that lands the bare host matches on a path. */
    private fun apiProxyRoute() =
        routes(emptyList()).routes.single {
            it.match?.single()?.host == listOf("api.example.com") && it.match?.single()?.path == null
        }

    private fun apiRootRoute() =
        routes(emptyList()).routes.single {
            it.match?.single()?.host == listOf("api.example.com") && it.match?.single()?.path != null
        }

    private fun page(
        tenantName: String,
        pageName: String,
        tenantResourceId: String,
        environmentResourceId: String,
        serviceResourceId: String,
        environmentName: String = "default",
        domains: List<String> = emptyList(),
        default: Boolean = true,
        deployed: Boolean = true,
        logFields: Map<String, String> = emptyMap(),
    ) = Page(
        tenantName,
        pageName,
        environmentName,
        TenantResourceId(tenantResourceId),
        EnvironmentResourceId(environmentResourceId),
        ServiceResourceId(serviceResourceId),
        domains,
        default = default,
        deployed = deployed,
        logFields = logFields,
    )

    private fun server(config: CaddyConfig) =
        config.apps
            .shouldNotBeNull()
            .http
            .shouldNotBeNull()
            .servers["blcks"]
            .shouldNotBeNull()

    /** The host routes, i.e. everything but the leading http to https redirect. */
    private fun hostRoutes(pages: List<Page>) = routes(pages).routes.drop(1)

    /**
     * The platform's own host routes, which the page routes come after: the landing of the bare
     * api host, the api proxy, the s3 host, the refusal of keycloak's admin surface, the idp
     * proxy, the console, the static host and the root domain. A route added there moves the page
     * routes, so the offset is written once here.
     */
    private val platformRouteCount = 8

    @Test
    fun `the api host is derived from the root domain`() {
        manager.apiHost shouldBe "api.example.com"
    }

    @Test
    fun `the idp host proxies to the configured keycloak server`() {
        manager.idpHost shouldBe "idp.example.com"

        val route = idpProxyRoute()

        val proxy = route.handle.filterIsInstance<CaddyReverseProxy>().single()
        proxy.upstreams.single().dial shouldBe "keycloak.example.internal:8081"
    }

    /**
     * The admin console and the master realm are refused rather than proxied: whoever holds the
     * admin password would otherwise administer every realm from anywhere. The config stack
     * reaches them through an ssh tunnel instead.
     */
    @Test
    fun `the keycloak admin surface is refused on the idp host`() {
        val route = idpAdminRoute()

        route.match!!.single().path shouldBe
            listOf("/admin", "/admin/*", "/realms/master", "/realms/master/*")

        // an error rather than a response, so the themed forbidden page answers it
        val error = route.handle.filterIsInstance<CaddyError>().single()
        error.statusCode shouldBe CaddyProxyManager.FORBIDDEN

        // nothing may reach the proxy behind it
        route.terminal shouldBe true
    }

    /** The refusal has to be matched before the route that would proxy the same request. */
    @Test
    fun `the admin refusal comes before the idp proxy route`() {
        val routes = routes(emptyList()).routes

        routes.indexOf(idpAdminRoute()) shouldBeLessThan routes.indexOf(idpProxyRoute())
    }

    /**
     * Only the master realm is refused. The console and the cli log in through the blcks realm,
     * and the api validates its bearer tokens against that realm's jwks.
     */
    @Test
    fun `the realm the platform serves is not refused`() {
        val paths = idpAdminRoute().match!!.single().path!!

        paths.none { it.startsWith("/realms/blcks") } shouldBe true
    }

    @Test
    fun `https is served with automatic certificates unless ssl is disabled`() {
        val config = manager.config(emptyList())

        config.apps
            .shouldNotBeNull()
            .tls
            .shouldNotBeNull()
            .automation
            .shouldNotBeNull()
            .policies
            .single()
            .issuers
            .single()
            .email shouldBe "info@example.com"

        val server =
            config.apps
                .shouldNotBeNull()
                .http
                .shouldNotBeNull()
                .servers
                .getValue("blcks")
        server.listen shouldBe listOf(":80", ":443")
        server.automaticHttps shouldBe null
    }

    @Test
    fun `ssl disabled serves plain http only`() {
        val config = manager(sslDisable = true).config(emptyList())

        config.apps.shouldNotBeNull().tls shouldBe null

        val server = server(config)
        server.listen shouldBe listOf(":80")
        server.automaticHttps
            .shouldNotBeNull()
            .disable shouldBe true
    }

    @Test
    fun `a request arriving over http is redirected to the same address over https`() {
        // the redirect has to come before the host routes, or they would answer the
        // request over http themselves
        val route = routes(emptyList()).routes.first()

        route.match
            .shouldNotBeNull()
            .single()
            .protocol shouldBe "http"
        route.terminal shouldBe true

        val response = route.handle.single().shouldBeInstanceOf<CaddyStaticResponse>()
        // 308 keeps method and body, so a redirected upload is not turned into a GET
        response.statusCode shouldBe 308
        response.headers
            .shouldNotBeNull()
            .getValue("Location")
            .single() shouldBe "https://{http.request.host}{http.request.uri}"
    }

    @Test
    fun `ssl disabled serves http without redirecting it`() {
        val server = server(manager(sslDisable = true).config(emptyList()))

        server.routes.none { it.match?.single()?.protocol == "http" } shouldBe true
        server.routes
            .first()
            .match
            .shouldNotBeNull()
            .single()
            .host shouldBe listOf("api.example.com")
    }

    @Test
    fun `reconcile pushes the configuration on every call`() {
        val caddyManager = mock(CaddyManager::class.java)
        val manager = manager(caddyManager = caddyManager)

        manager.reconcile()
        manager.reconcile()

        verify(caddyManager, times(2)).updateApps(anyArg())
    }

    @Test
    fun `reconcile tolerates an unreachable caddy and pushes again on the next run`() {
        val caddyManager = mock(CaddyManager::class.java)
        doThrow(RuntimeException("connection refused")).`when`(caddyManager).updateApps(anyArg())
        val manager = manager(caddyManager = caddyManager)

        manager.reconcile()

        reset(caddyManager)
        manager.reconcile()

        verify(caddyManager, times(1)).updateApps(anyArg())
    }

    @Test
    fun `only the keycloak route probes a health endpoint`() {
        val server = routes(emptyList())

        // the application pushes this config, so its own routes carry no probe;
        // dial failures still route into the maintenance error page
        val controllerHosts = listOf("api.example.com", "s3.example.com", "console.example.com")
        controllerHosts.forEach { host ->
            // the proxying route of each host: the landing of the bare api host matches on a path
            val route =
                server.routes.single {
                    it.match?.single()?.host == listOf(host) && it.match?.single()?.path == null
                }
            route.handle
                .filterIsInstance<CaddyReverseProxy>()
                .single()
                .healthChecks shouldBe null
        }

        val check =
            idpProxyRoute()
                .handle
                .filterIsInstance<CaddyReverseProxy>()
                .single()
                .healthChecks
                .shouldNotBeNull()
                .active
                .shouldNotBeNull()
        check.uri shouldBe "/health/ready"
        check.port shouldBe CaddyProxyManager.KEYCLOAK_MANAGEMENT_PORT
        check.expectStatus shouldBe 200
    }

    private fun errorRoute(
        server: CaddyServer,
        expression: String,
    ) = server.errors
        .shouldNotBeNull()
        .routes
        .single { it.match?.singleOrNull()?.expression == expression }

    /** A missing file and a refused path answer with a themed page, not an empty body. */
    @Test
    fun `a 404 and a 403 serve their themed pages with their own status`() {
        val server = routes(emptyList())

        listOf(
            Triple("{http.error.status_code} == 404", "/not-found.html", 404),
            Triple("{http.error.status_code} == 403", "/forbidden.html", 403),
        ).forEach { (expression, page, status) ->
            val route = errorRoute(server, expression)
            route.handle
                .filterIsInstance<CaddyRewrite>()
                .single()
                .uri shouldBe page
            val fileServer = route.handle.filterIsInstance<CaddyFileServer>().single()
            fileServer.root shouldBe "/srv/error-pages"
            fileServer.statusCode shouldBe status
        }
    }

    @Test
    fun `proxy errors serve the maintenance page with a 503`() {
        val server = routes(emptyList())

        val errorRoute = errorRoute(server, "{http.error.status_code} in [502, 503, 504]")

        errorRoute.handle
            .filterIsInstance<CaddyRewrite>()
            .single()
            .uri shouldBe "/maintenance.html"
        val fileServer = errorRoute.handle.filterIsInstance<CaddyFileServer>().single()
        fileServer.root shouldBe "/srv/error-pages"
        fileServer.statusCode shouldBe 503
    }

    @Test
    fun `a page is served under its name, tenant and root domain from its own data directory`() {
        manager.pageHost("acme", "blog") shouldBe "blog.acme.example.com"
        // the host is named, the directory is keyed by resource ids
        manager.pageRoot(
            TenantResourceId("tenant-1"),
            EnvironmentResourceId("environment-1"),
            ServiceResourceId("service-1"),
        ) shouldBe "/srv/pages/tenants/tenant-1/environments/environment-1/services/service-1/s3/data"
    }

    @Test
    fun `the config proxies the api host to the configured local address`() {
        val server = routes(emptyList())

        server.listen shouldBe listOf(":80", ":443")

        val route = apiProxyRoute()
        route.terminal shouldBe true

        // no path matcher: every path reaches the controller, the openapi spec at /api-docs and
        // the swagger ui that renders it included
        route.match
            .shouldNotBeNull()
            .single()
            .path shouldBe null

        val proxy = route.handle.filterIsInstance<CaddyReverseProxy>().single()
        proxy.upstreams.single().dial shouldBe "backend.example.internal:9090"
    }

    @Test
    fun `the bare api host lands on the swagger ui`() {
        val route = apiRootRoute()
        route.terminal shouldBe true

        // only the root, so nothing below it is redirected away from the controller
        route.match
            .shouldNotBeNull()
            .single()
            .path shouldBe listOf("/")

        val response = route.handle.filterIsInstance<CaddyStaticResponse>().single()
        response.headers?.get("Location") shouldBe listOf("https://api.example.com/swagger-ui.html")
        // temporary, so it can be taken back without waiting out browser caches
        response.statusCode shouldBe 302
    }

    @Test
    fun `the landing of the bare api host is answered before the proxy`() {
        val apiRoutes =
            hostRoutes(emptyList()).takeWhile { it.match?.single()?.host == listOf("api.example.com") }

        // both are terminal, so the one matching the root has to come first to be reached at all
        apiRoutes.map { it.match?.single()?.path } shouldBe listOf(listOf("/"), null)
    }

    @Test
    fun `the config proxies the s3 host to the applications s3 api`() {
        val route = hostRoutes(emptyList())[2]

        route.match
            .shouldNotBeNull()
            .single()
            .host shouldBe listOf("s3.example.com")
        route.terminal shouldBe true

        // clients address buckets at the root of the s3 host; the path is prefixed on the way in
        val rewrite = route.handle.filterIsInstance<CaddyRewrite>().single()
        rewrite.uri shouldBe "/s3{http.request.uri}"

        val proxy = route.handle.filterIsInstance<CaddyReverseProxy>().single()
        proxy.upstreams.single().dial shouldBe "backend.example.internal:9090"
    }

    @Test
    fun `the s3 endpoint is the s3 host under the scheme it is served with`() {
        manager.s3Host shouldBe "s3.example.com"
        // a signed upload is not replayed against a redirect, so the endpoint handed
        // to clients has to be the address that answers it
        manager.s3Endpoint shouldBe "https://s3.example.com"
        manager(sslDisable = true).s3Endpoint shouldBe "http://s3.example.com"
    }

    @Test
    fun `the console host proxies to the applications console`() {
        manager.consoleHost shouldBe "console.example.com"

        val route =
            routes(emptyList()).routes.single { route ->
                route.match?.single()?.host == listOf("console.example.com")
            }
        route.terminal shouldBe true

        // browsers address the console at the root of this host; the path is prefixed on the way in
        val rewrite = route.handle.filterIsInstance<CaddyRewrite>().single()
        rewrite.uri shouldBe "/console{http.request.uri}"

        val proxy = route.handle.filterIsInstance<CaddyReverseProxy>().single()
        proxy.upstreams.single().dial shouldBe "backend.example.internal:9090"
    }

    @Test
    fun `the static host serves files from the static directory`() {
        manager.staticHost shouldBe "static.example.com"

        val route =
            routes(emptyList()).routes.single { route ->
                route.match?.single()?.host == listOf("static.example.com")
            }
        route.terminal shouldBe true

        val fileServer = route.handle.filterIsInstance<CaddyFileServer>().single()
        fileServer.root shouldBe "/srv/static"
        // files only: an empty list is not caddy's default (index.html, index.txt), so a
        // directory is answered with a 404 rather than with an index document
        fileServer.indexNames shouldBe emptyList()
        // nothing rewrites the request, and no `browse` handler lists the directory
        route.handle.filterIsInstance<CaddyRewrite>().shouldHaveSize(0)
    }

    @Test
    fun `the bare root domain redirects to the console`() {
        val route =
            routes(emptyList()).routes.single { it.match?.single()?.host == listOf("example.com") }
        route.terminal shouldBe true

        val response = route.handle.filterIsInstance<CaddyStaticResponse>().single()
        response.headers?.get("Location") shouldBe listOf("https://console.example.com")
        // temporary, so a landing page put here later is not fighting browser caches
        response.statusCode shouldBe 302
    }

    /** The headers a route sets, as name to value; a route sets each name once. */
    private fun responseHeaders(route: CaddyRoute) =
        route.handle
            .filterIsInstance<CaddyHeaders>()
            .singleOrNull()
            ?.response
            ?.set
            ?.mapValues { (_, values) -> values.single() }
            .orEmpty()

    private fun hostRoute(
        host: String,
        manager: CaddyProxyManager = this.manager,
    ) = server(manager.config(emptyList())).routes.single { it.match?.single()?.host == listOf(host) }

    @Test
    fun `every platform host declares that it is served over https alone`() {
        hostRoutes(emptyList()).forEach { route ->
            responseHeaders(route)["Strict-Transport-Security"] shouldBe "max-age=31536000; includeSubDomains"
        }
    }

    @Test
    fun `the transport declaration asks for no preloading`() {
        // a preloaded root domain is hard to take back, and it covers names this platform
        // does not serve
        responseHeaders(apiProxyRoute())["Strict-Transport-Security"].shouldNotBeNull() shouldNotContain "preload"
    }

    @Test
    fun `ssl disabled sends no transport declaration`() {
        // there is no https to point a browser at, and a browser ignores the header on a plain
        // http response anyway
        val manager = manager(sslDisable = true)

        server(manager.config(emptyList())).routes.forEach { route ->
            responseHeaders(route) shouldNotContainKey "Strict-Transport-Security"
        }
    }

    @Test
    fun `the api host refuses framing and sniffing and holds back the referrer`() {
        responseHeaders(apiProxyRoute()) shouldContainAll
            mapOf(
                "X-Frame-Options" to "DENY",
                "X-Content-Type-Options" to "nosniff",
                "Referrer-Policy" to "strict-origin-when-cross-origin",
            )
    }

    @Test
    fun `the api host sends no content security policy`() {
        // the swagger ui the bare host lands on needs its own inline script and style
        responseHeaders(apiProxyRoute()) shouldNotContainKey "Content-Security-Policy"
        responseHeaders(apiRootRoute()) shouldNotContainKey "Content-Security-Policy"
    }

    @Test
    fun `the s3 and static hosts refuse framing and sniffing`() {
        listOf("s3.example.com", "static.example.com").forEach { host ->
            responseHeaders(hostRoute(host)) shouldContainAll
                mapOf(
                    "X-Frame-Options" to "DENY",
                    "X-Content-Type-Options" to "nosniff",
                )
        }
    }

    @Test
    fun `the idp host gets the transport declaration and nothing else`() {
        // keycloak sends the other headers itself and means them: its `no-referrer` keeps an
        // authorization code out of the referrer, and its policy is a setting of the realm
        listOf(idpProxyRoute(), idpAdminRoute()).forEach { route ->
            responseHeaders(route).keys shouldBe setOf("Strict-Transport-Security")
        }
    }

    @Test
    fun `the console is framed by itself alone`() {
        // keycloak-js checks the session by loading the console's own silent-check-sso.html in a
        // hidden iframe, which `DENY` and `frame-ancestors 'none'` refuse as well
        val headers = responseHeaders(hostRoute("console.example.com"))

        headers["X-Frame-Options"] shouldBe "SAMEORIGIN"
        headers["Content-Security-Policy"].shouldNotBeNull() shouldContain "frame-ancestors 'self'"
    }

    @Test
    fun `the console policy names the hosts of its own environment`() {
        val policy = responseHeaders(hostRoute("console.example.com"))["Content-Security-Policy"].shouldNotBeNull()

        policy shouldContain
            "connect-src 'self' https://api.example.com https://idp.example.com https://static.example.com"
        // the third party cookie probe of keycloak-js is an iframe on the realm
        policy shouldContain "frame-src 'self' https://idp.example.com"
        policy shouldContain "form-action 'self' https://idp.example.com"
        policy shouldContain "default-src 'self'"
        policy shouldContain "object-src 'none'"
        policy shouldContain "script-src 'self'"
        // angular writes the styles of a component into the document as it renders it
        policy shouldContain "style-src 'self' 'unsafe-inline'"
    }

    @Test
    fun `the console policy lets the chat widget load`() {
        val policy = responseHeaders(hostRoute("console.example.com"))["Content-Security-Policy"].shouldNotBeNull()

        policy shouldContain "script-src 'self' https://*.tawk.to"
        // the widget talks to a numbered host over a websocket
        policy shouldContain "wss://*.tawk.to"
        policy shouldContain "frame-src 'self' https://idp.example.com https://*.tawk.to"
        policy shouldContain "media-src 'self' https://*.tawk.to"
        // the chat adds sources, never 'unsafe-inline' or 'unsafe-eval' for scripts
        policy.split("; ").first { it.startsWith("script-src") } shouldNotContain "unsafe"
    }

    @Test
    fun `the console policy follows the scheme the environment is served with`() {
        val policy =
            responseHeaders(
                hostRoute("console.example.com", manager(sslDisable = true)),
            )["Content-Security-Policy"].shouldNotBeNull()

        // the local stack serves plain http, where an https source matches nothing
        policy shouldContain
            "connect-src 'self' http://api.example.com http://idp.example.com http://static.example.com"
    }

    @Test
    fun `the console switches off the browser features it does not use`() {
        responseHeaders(hostRoute("console.example.com"))["Permissions-Policy"]
            .shouldNotBeNull() shouldContain "camera=()"
    }

    @Test
    fun `a page of a tenant gets no headers of the platform`() {
        // the content is the tenant's, and a custom domain of theirs can be moved away
        val pageRoutes =
            hostRoutes(
                listOf(
                    page(
                        "acme",
                        "blog",
                        "tenant-1",
                        "environment-1",
                        "service-1",
                        domains = listOf("acme.example.org"),
                    ),
                ),
            ).drop(platformRouteCount)

        pageRoutes shouldHaveSize 2
        pageRoutes.forEach { responseHeaders(it).shouldBeEmpty() }
    }

    @Test
    fun `the config serves every page from its own data directory`() {
        val routes =
            hostRoutes(
                listOf(
                    page("acme", "blog", "tenant-1", "environment-1", "service-1"),
                    page("acme", "docs", "tenant-1", "environment-1", "service-2"),
                    page("globex", "www", "tenant-2", "environment-2", "service-3"),
                ),
            )

        // the api landing, api, s3, idp admin refusal, idp, console, static and root domain
        // routes plus one per page
        routes shouldHaveSize 11

        val pageRoutes = routes.drop(platformRouteCount)
        pageRoutes.map {
            it.match!!
                .single()
                .host!!
                .single()
        } shouldBe
            listOf("blog.acme.example.com", "docs.acme.example.com", "www.globex.example.com")

        val fileServer =
            pageRoutes
                .first()
                .handle
                .single()
                .shouldBeInstanceOf<CaddyFileServer>()
        fileServer.root shouldBe "/srv/pages/tenants/tenant-1/environments/environment-1/services/service-1/s3/data"
        fileServer.indexNames shouldBe listOf("index.html")
    }

    @Test
    fun `a domain serves the content of the environment it is assigned to`() {
        val routes =
            hostRoutes(
                listOf(
                    page("acme", "blog", "tenant-1", "environment-1", "service-1", domains = listOf("acme.test")),
                    page(
                        "acme",
                        "blog",
                        "tenant-1",
                        "environment-2",
                        "service-1",
                        environmentName = "staging",
                        domains = listOf("staging.acme.test"),
                        default = false,
                    ),
                ),
            )

        // the page host and its domain for the default environment, the domain alone for staging
        val pageRoutes = routes.drop(platformRouteCount)
        pageRoutes.map {
            it.match!!
                .single()
                .host!!
                .single()
        } shouldBe listOf("blog.acme.example.com", "acme.test", "staging.acme.test")

        pageRoutes.map {
            it.handle
                .single()
                .shouldBeInstanceOf<CaddyFileServer>()
                .root
        } shouldBe
            listOf(
                "/srv/pages/tenants/tenant-1/environments/environment-1/services/service-1/s3/data",
                "/srv/pages/tenants/tenant-1/environments/environment-1/services/service-1/s3/data",
                "/srv/pages/tenants/tenant-1/environments/environment-2/services/service-1/s3/data",
            )
    }

    /**
     * DomainService refuses such a domain; this is the backstop for a row that predates the
     * refusal. Without it the route would serve one tenant's content under another tenant's page
     * host, or under a host of the platform.
     */
    @Test
    fun `a domain below the root domain is never routed`() {
        val routes =
            hostRoutes(
                listOf(
                    page(
                        "aaa-mallory",
                        "site",
                        "tenant-1",
                        "environment-1",
                        "service-1",
                        domains = listOf("blog.acme.example.com", "login.example.com", "example.com", "mallory.org"),
                    ),
                    page(
                        "aaa-mallory",
                        "site",
                        "tenant-1",
                        "environment-2",
                        "service-1",
                        environmentName = "staging",
                        domains = listOf("shop.default.acme.example.com"),
                        default = false,
                    ),
                ),
            )

        routes.drop(platformRouteCount).map {
            it.match!!
                .single()
                .host!!
                .single()
        } shouldBe listOf("site.aaa-mallory.example.com", "mallory.org")
    }

    // a domain is assigned before the first rollout: the host exists so its certificate is
    // issued, and answers with the maintenance page until there is something to serve
    @Test
    fun `an environment without a deployment answers with the maintenance page`() {
        val routes =
            hostRoutes(
                listOf(
                    page(
                        "acme",
                        "blog",
                        "tenant-1",
                        "environment-2",
                        "service-1",
                        environmentName = "staging",
                        domains = listOf("staging.acme.test"),
                        default = false,
                        deployed = false,
                    ),
                ),
            )

        val route = routes.drop(platformRouteCount).single()
        route.handle
            .filterIsInstance<CaddyRewrite>()
            .single()
            .uri shouldBe "/maintenance.html"
        val fileServer = route.handle.filterIsInstance<CaddyFileServer>().single()
        fileServer.root shouldBe "/srv/error-pages"
        fileServer.statusCode shouldBe 503
    }

    @Test
    fun `reconcile pushes the logging configuration, which the apps push does not carry`() {
        val caddyManager = mock(CaddyManager::class.java)
        val manager = manager(caddyManager = caddyManager)

        manager.reconcile()

        verify(caddyManager, times(1)).updateApps(anyArg())
        verify(caddyManager, times(1)).updateLogging(anyArg())
    }

    @Test
    fun `the server enables access logging`() {
        routes(emptyList()).logs.shouldNotBeNull()
    }

    @Test
    fun `the access log masks client addresses and drops credential query parameters`() {
        val log =
            manager
                .config(emptyList())
                .logging
                .shouldNotBeNull()
                .logs
                .getValue("access")

        log.writer.shouldNotBeNull().filename shouldBe "/var/log/caddy/access.log"

        val fields =
            log.encoder
                .shouldNotBeNull()
                .fields
                .shouldNotBeNull()
        fields.getValue("request>remote_ip").ipv4Cidr shouldBe 24
        fields.getValue("request>client_ip").ipv6Cidr shouldBe 56

        // presigned s3 urls carry their credentials in the query string
        fields
            .getValue("request>uri")
            .actions
            .shouldNotBeNull()
            .mapNotNull { it.parameter } shouldContain "X-Amz-Signature"
    }

    @Test
    fun `a page route carries the resource fields identifying its page`() {
        val page =
            page(
                "acme",
                "blog",
                "tenant-1",
                "environment-1",
                "service-1",
                logFields = mapOf("tenant_resource_id" to "tenant-1", "service_resource_id" to "service-1"),
            )

        val route =
            routes(listOf(page)).routes.single {
                it.match?.single()?.host == listOf("blog.acme.example.com")
            }

        route.handle.filterIsInstance<CaddyLogAppend>() shouldBe
            listOf(
                CaddyLogAppend("tenant_resource_id", "tenant-1"),
                CaddyLogAppend("service_resource_id", "service-1"),
            )
        // the fields never reach the record unless they run before the response is written
        route.handle.first().shouldBeInstanceOf<CaddyLogAppend>()
    }

    @Test
    fun `a custom domain carries the same fields as the page it serves`() {
        val page =
            page(
                "acme",
                "blog",
                "tenant-1",
                "environment-1",
                "service-1",
                domains = listOf("www.acme.test"),
                logFields = mapOf("service_resource_id" to "service-1"),
            )

        val server = routes(listOf(page))
        val pageRoute = server.routes.single { it.match?.single()?.host == listOf("blog.acme.example.com") }
        val domainRoute = server.routes.single { it.match?.single()?.host == listOf("www.acme.test") }

        domainRoute.handle.filterIsInstance<CaddyLogAppend>() shouldBe
            pageRoute.handle.filterIsInstance<CaddyLogAppend>()
    }

    @Test
    fun `the platform hosts are marked as platform traffic`() {
        val server = routes(emptyList())

        listOf(
            "api.example.com",
            "s3.example.com",
            // both of them: the refusal of the admin surface is platform traffic too
            "idp.example.com",
            "console.example.com",
            "static.example.com",
        ).forEach { host ->
            val hostRoutes = server.routes.filter { it.match?.single()?.host == listOf(host) }
            hostRoutes.shouldNotBeEmpty()

            hostRoutes.forEach { route ->
                route.handle.filterIsInstance<CaddyLogAppend>().single() shouldBe
                    CaddyLogAppend(CaddyProxyManager.SCOPE_FIELD, CaddyProxyManager.PLATFORM_SCOPE)
            }
        }
    }

    private fun tenant(
        name: String,
        resourceId: String,
    ) = TestEntities.TENANT.copy(id = TenantId(UUID.randomUUID()), name = TenantName(name), resourceId = TenantResourceId(resourceId))

    private fun TenantEntity.reference() = TenantEntityReference(id, resourceId, name, logsAccountId)

    private fun environment(
        tenant: TenantEntity,
        name: String,
        resourceId: String,
        default: Boolean,
    ) = TestEntities.ENVIRONMENT.copy(
        id = EnvironmentId(UUID.randomUUID()),
        name = EnvironmentName(name),
        resourceId = EnvironmentResourceId(resourceId),
        tenant = tenant.reference(),
        publicDefault = default,
    )

    private fun EnvironmentEntity.reference() = EnvironmentEntityReference(id, resourceId, name, tenant, logsProjectId)

    private fun pageService(
        tenant: TenantEntity,
        name: String,
        resourceId: String,
    ) = TestEntities.SERVICE.copy(
        id = ServiceId(UUID.randomUUID()),
        name = ServiceName(name),
        resourceId = ServiceResourceId(resourceId),
        resourceGroup =
            ResourceGroupEntityReference(
                TestEntities.RESOURCE_GROUP_REFERENCE.id,
                TestEntities.RESOURCE_GROUP_REFERENCE.resourceId,
                TestEntities.RESOURCE_GROUP_REFERENCE.name,
                tenant.reference(),
            ),
    )

    private fun ServiceEntity.reference() = ServiceEntityReference(id, resourceId, name, type, version, resourceGroup)

    private fun deployment(
        service: ServiceEntity,
        environment: EnvironmentEntity,
        resourceId: String,
    ) = TestEntities.DEPLOYMENT.copy(
        id = DeploymentId(UUID.randomUUID()),
        resourceId = DeploymentResourceId(resourceId),
        service = service.reference(),
        environment = environment.reference(),
    )

    private fun domain(
        service: ServiceEntity,
        environment: EnvironmentEntity,
        name: String,
    ) = TestEntities.DOMAIN.copy(
        id = DomainId(UUID.randomUUID()),
        name = DomainName(name),
        tenant = environment.tenant,
        assignment = DomainAssignment(service.reference(), environment.reference()),
    )

    /**
     * pages() runs on every reconcile, so it reads the tenants, the environments, the pages, the
     * domains and the deployments of the whole estate once each and indexes them, rather than
     * reading per tenant and per page. The entries still come out per tenant, page and
     * environment: the default environment always, another one once the page is deployed or a
     * domain is assigned there, and one with neither not at all.
     */
    @Test
    fun `pages reads the estate once and builds an entry per page and environment`() {
        val acme = TestEntities.TENANT
        val globex = tenant("globex", "tenant-globex-rid")
        val acmeProduction = environment(acme, "production", "environment-acme-production-rid", default = true)
        val acmeStaging = environment(acme, "staging", "environment-acme-staging-rid", default = false)
        val acmeIdle = environment(acme, "idle", "environment-acme-idle-rid", default = false)
        val globexProduction = environment(globex, "production", "environment-globex-production-rid", default = true)
        val website = pageService(acme, "website", "service-website-rid")
        val docs = pageService(globex, "docs", "service-docs-rid")

        `when`(tenantService.list(anyArg())).thenReturn(listOf(acme, globex))
        `when`(environmentService.listActive(anyArg())).thenReturn(listOf(acmeIdle, acmeProduction, acmeStaging, globexProduction))
        `when`(serviceService.listByType(anyArg(), anyArg())).thenReturn(listOf(website, docs))
        `when`(domainService.listAssigned(anyArg())).thenReturn(listOf(domain(docs, globexProduction, "docs.example.com")))
        `when`(deploymentService.listActive(anyArg())).thenReturn(listOf(deployment(website, acmeStaging, "deployment-staged-rid")))

        val pages = manager.pages()

        pages.map { Triple(it.tenantName, it.pageName, it.environmentName) } shouldBe
            listOf(
                Triple("acme", "website", "production"),
                Triple("acme", "website", "staging"),
                Triple("globex", "docs", "production"),
            )
        pages[0].default shouldBe true
        pages[0].deployed shouldBe false
        pages[0].domains shouldBe emptyList()
        pages[1].default shouldBe false
        pages[1].deployed shouldBe true
        pages[1].logFields["deployment_resource_id"] shouldBe "deployment-staged-rid"
        pages[2].deployed shouldBe false
        pages[2].domains shouldBe listOf("docs.example.com")
        pages[2].tenantResourceId.id shouldBe "tenant-globex-rid"
        pages[2].environmentResourceId.id shouldBe "environment-globex-production-rid"
        pages[2].serviceResourceId.id shouldBe "service-docs-rid"

        verify(tenantService, times(1)).list(anyArg())
        verify(environmentService, times(1)).listActive(anyArg())
        verify(serviceService, times(1)).listByType(anyArg(), anyArg())
        verify(domainService, times(1)).listAssigned(anyArg())
        verify(deploymentService, times(1)).listActive(anyArg())
    }

    /**
     * PagesService refuses to assign a pending domain; this is the backstop for a row assigned
     * before verification existed. Nothing proves its tenant controls the name, so it gets no
     * route and no certificate, and the environment it alone would have reached is not listed.
     */
    @Test
    fun `pages leaves a pending domain out`() {
        val acme = TestEntities.TENANT
        val production = environment(acme, "production", "environment-acme-production-rid", default = true)
        val staging = environment(acme, "staging", "environment-acme-staging-rid", default = false)
        val website = pageService(acme, "website", "service-website-rid")

        `when`(tenantService.list(anyArg())).thenReturn(listOf(acme))
        `when`(environmentService.listActive(anyArg())).thenReturn(listOf(production, staging))
        `when`(serviceService.listByType(anyArg(), anyArg())).thenReturn(listOf(website))
        `when`(domainService.listAssigned(anyArg())).thenReturn(
            listOf(
                domain(website, production, "www.example.org"),
                domain(website, production, "pending.example.org").copy(verified = null),
                domain(website, staging, "staging.example.org").copy(verified = null),
            ),
        )
        `when`(deploymentService.listActive(anyArg())).thenReturn(emptyList())

        val pages = manager.pages()

        pages.map { it.environmentName } shouldBe listOf("production")
        pages.single().domains shouldBe listOf("www.example.org")
    }
}
