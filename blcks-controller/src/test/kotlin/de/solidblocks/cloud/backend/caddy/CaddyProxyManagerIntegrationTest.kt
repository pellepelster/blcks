package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PageCredentials
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.CONTAINER_PAGES_ROOT
import de.solidblocks.cloud.controller.testsupport.CONTAINER_STATIC_ROOT
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.caddyContainer
import de.solidblocks.cloud.controller.testsupport.rawHttpGet
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.s3.S3Configuration
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.test.context.ActiveProfiles
import org.testcontainers.Testcontainers
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import software.amazon.awssdk.http.ContentStreamProvider
import software.amazon.awssdk.http.SdkHttpMethod
import software.amazon.awssdk.http.SdkHttpRequest
import software.amazon.awssdk.http.auth.aws.signer.AwsV4FamilyHttpSigner
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity
import java.io.BufferedReader
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import org.testcontainers.junit.jupiter.Testcontainers as TestcontainersExtension

/** Fixed application port, so the configured local address can name it up front. */
private const val APPLICATION_PORT = 18099

/** Fixed management port, so parallel test JVMs do not collide on the default. */
private const val MANAGEMENT_PORT = 18098

/**
 * End to end: on startup [CaddyProxyManager] registers `api.<root-domain>` in a real Caddy, and a
 * request carrying that host name is proxied to this application.
 *
 * Name resolution is not exercised, because mapping a host name to an address is dns configuration
 * rather than application behaviour. The request goes to Caddy with an explicit `Host` header,
 * which is what its host matcher routes on; a raw socket is used because the JDK clients block
 * that header.
 */
@TestcontainersExtension
@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        CaddyProxyManagerIntegrationTest.CaddyTestConfiguration::class,
    ],
    // a fixed port, so the configured local address matches the running application
    webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
    properties = [
        // replaces the mocked CaddyManager of the shared test configuration
        "spring.main.allow-bean-definition-overriding=true",
        "server.port=$APPLICATION_PORT",
        "solidblocks.root-domain=proxy-test.local",
        // no certificate can be issued for the container's host names, so the proxying
        // is exercised over plain http - which the config only serves without redirecting
        // to https when ssl is disabled (see CaddyProxyManagerTest for the redirect, and
        // CaddyManagerIntegrationTest for caddy honoring it)
        "solidblocks.ssl-disable=true",
        // the application runs on the host; testcontainers exposes it to the container
        // under this alias (see exposeHostPorts below)
        "solidblocks.addresses.local-address=http://host.testcontainers.internal:$APPLICATION_PORT",
        "management.server.port=$MANAGEMENT_PORT",
        "solidblocks.s3.data-dir-web=$CONTAINER_PAGES_ROOT",
        "solidblocks.s3.data-dir=${'$'}{java.io.tmpdir}/caddy-proxy-test-s3",
        // the static directory as caddy sees it; a deployed environment mounts the host
        // directory at the same path, so no such override is needed there
        "solidblocks.static-dir=$CONTAINER_STATIC_ROOT",
    ],
)
class CaddyProxyManagerIntegrationTest
    @Autowired
    constructor(
        private val caddyManager: CaddyManager,
        private val caddyProxyManager: CaddyProxyManager,
        private val serviceService: ServiceService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val pagesService: PagesService,
        private val environmentService: de.solidblocks.cloud.backend.environment.EnvironmentService,
        private val deploymentService: de.solidblocks.cloud.backend.deployment.DeploymentService,
    ) {
        @TestConfiguration
        @EnableWebSecurity
        @Import(S3Configuration::class)
        class CaddyTestConfiguration {
            @Bean
            fun caddyManager(): CaddyManager = CaddyManager("http://${caddy.host}:${caddy.getMappedPort(2019)}")
        }

        @Test
        fun `the api and s3 hosts are registered in caddy on startup`() {
            // the startup hook ran with the context, so the route is already configured
            val servers =
                caddyManager
                    .config()
                    .shouldNotBeNull()
                    .apps
                    .shouldNotBeNull()
                    .http
                    .shouldNotBeNull()
                    .servers

            // the two api routes and the s3 route come first; page routes (pushed by other
            // tests) follow. The first api route lands the bare host on the swagger ui, the
            // second proxies everything else.
            servers
                .getValue("blcks")
                .routes
                .take(3)
                .map {
                    it.match!!
                        .single()
                        .host!!
                        .single()
                } shouldBe
                listOf("api.proxy-test.local", "api.proxy-test.local", "s3.proxy-test.local")
        }

        /**
         * The redirect is answered by caddy, so the path matcher has to select the bare host in
         * caddy's own semantics and not only in the config model.
         */
        @Test
        fun `caddy answers the bare api host with a redirect to the swagger ui`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.apiHost, path = "/")

            response shouldContain "302 Found"
            response shouldContain "Location: http://api.proxy-test.local/swagger-ui.html"
        }

        /** Only the root is redirected: everything below it still reaches the application. */
        @Test
        fun `a path below the bare api host is proxied and not redirected`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.apiHost, path = "/api/v1/info")

            response shouldContain "200 OK"
            response shouldContain "Via: 1.1 Caddy"
        }

        /** The swagger ui and the spec it renders are served on the api host, unauthenticated. */
        @Test
        fun `the swagger ui and the openapi spec are served on the api host`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val ui = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.apiHost, path = "/swagger-ui/index.html")
            ui shouldContain "200 OK"
            // the blcks theme, added to the page by SwaggerUiThemeConfig
            ui shouldContain "--blcks-green"

            val spec = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.apiHost, path = "/api-docs/swagger-config")
            spec shouldContain "200 OK"
            spec shouldContain "/api-docs/core"
        }

        @Test
        fun `requests for the api host are proxied to the application`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.apiHost, path = "/api/v1/info")

            response shouldContain "200 OK"
            // proxied by caddy, answered by the application
            response shouldContain "Via: 1.1 Caddy"
            // the info endpoint answers the configured root domain
            response shouldContain "\"rootDomain\":\"proxy-test.local\""
        }

        @Test
        fun `unsigned requests for the s3 host reach the s3 api`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            // a bucket at the root of the s3 host, not under the application's /s3 mount path
            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.s3Host, path = "/bucket1")

            // the s3 api answered (its xml error), so the host matched and the path was prefixed
            response shouldContain "403"
            response shouldContain "<Code>AccessDenied</Code>"
            response shouldContain "missing Authorization header"
        }

        @Test
        fun `signed requests for the s3 host are authenticated through the proxy`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            // a real page service, so its per-page credentials sign for its bucket
            val tenantName = randomName("tenant")
            tenantProvisioner.provision(tenantName, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(tenantName), adminPermissions())!!
            val page =
                serviceService.create(
                    tenant.id,
                    PagesService.TYPE,
                    "proxied",
                    emptyMap(),
                    ResourcePermissions.tenantPermissions(tenant.name),
                )
            // the keys come with the deployment that puts the page into the environment
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            deploymentService.create(page.id, environment.id, null, ResourcePermissions.tenantPermissions(tenant.name))
            val credentials = pagesService.credentials(page.id, environment.id, adminPermissions())!!
            val bucket = PagesService.bucket(tenantName, environment.name.name, page.name.name)

            val headers = signedS3Headers(caddyProxyManager.s3Host, "/$bucket", credentials)
            val response =
                rawHttpGet(
                    caddy.host,
                    caddy.getMappedPort(80),
                    host = caddyProxyManager.s3Host,
                    path = "/$bucket?list-type=2",
                    headers = headers,
                )

            // the signature verified and the access callback granted the page's own bucket
            response shouldNotContain "SignatureDoesNotMatch"
            response shouldNotContain "InvalidAccessKeyId"
            response shouldContain "<ListBucketResult"
        }

        @Test
        fun `requests for an unknown host are not proxied`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = "somewhere.else.local", path = "/api/v1/info")

            // caddy answers itself instead of proxying: no upstream response body
            response shouldNotContain "Via: 1.1 Caddy"
            response shouldNotContain "rootDomain"
        }

        @Test
        fun `a page is served from its own data directory`() {
            // the storage layout the S3 backend writes, keyed by resource ids
            val pageData =
                Path.of(
                    ModelConstants.pageDataDir(
                        pagesRoot.toString(),
                        TenantResourceId("tenant-1"),
                        EnvironmentResourceId("environment-1"),
                        ServiceResourceId("service-1"),
                    ),
                )
            Files.createDirectories(pageData)
            Files.writeString(pageData.resolve("index.html"), "<h1>acme blog</h1>")

            caddyManager.updateApps(
                caddyProxyManager.config(
                    listOf(
                        CaddyProxyManager.Page(
                            "acme",
                            "blog",
                            "default",
                            TenantResourceId("tenant-1"),
                            EnvironmentResourceId("environment-1"),
                            ServiceResourceId("service-1"),
                            emptyList(),
                            default = true,
                            deployed = true,
                        ),
                    ),
                ),
            )

            val response = get(caddy.host, caddy.getMappedPort(80), host = "blog.acme.proxy-test.local", path = "/")

            response shouldContain "200 OK"
            response shouldContain "<h1>acme blog</h1>"
        }

        @Test
        fun `the static host serves a file, and answers a directory with a 404`() {
            Files.writeString(staticRoot.resolve("robots.txt"), "User-agent: *")
            // an index document in the served tree: it must stay a plain file, reachable
            // by its own name and never answered for the directory holding it
            val directory = staticRoot.resolve("assets")
            Files.createDirectories(directory)
            Files.writeString(directory.resolve("index.html"), "<h1>listing</h1>")

            val file = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.staticHost, path = "/robots.txt")
            file shouldContain "200 OK"
            file shouldContain "User-agent: *"

            // no index document, and no listing either: the directory is a 404
            val dir = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.staticHost, path = "/assets/")
            dir shouldContain "404"
            dir shouldNotContain "<h1>listing</h1>"
            dir shouldNotContain "robots.txt"
        }

        @Test
        fun `a proxied response of the api host carries the security headers once`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.apiHost, path = "/api/v1/info")

            response shouldContain "200 OK"
            // the application sends `X-Frame-Options` and `X-Content-Type-Options` itself, so a
            // header that is not deferred would leave both values in the response
            headerValues(response, "X-Frame-Options") shouldBe listOf("DENY")
            headerValues(response, "X-Content-Type-Options") shouldBe listOf("nosniff")
            headerValues(response, "Referrer-Policy") shouldBe listOf("strict-origin-when-cross-origin")
        }

        @Test
        fun `the console host carries its content security policy`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.consoleHost, path = "/")

            headerValues(response, "Content-Security-Policy") shouldBe listOf(caddyProxyManager.consoleContentSecurityPolicy)
            // the console frames itself for the silent sso check
            headerValues(response, "X-Frame-Options") shouldBe listOf("SAMEORIGIN")
            headerValues(response, "Permissions-Policy").shouldNotBeEmpty()
        }

        @Test
        fun `a file served by caddy itself carries the security headers`() {
            Files.writeString(staticRoot.resolve("headers.txt"), "static")

            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.staticHost, path = "/headers.txt")

            response shouldContain "200 OK"
            headerValues(response, "X-Frame-Options") shouldBe listOf("DENY")
            headerValues(response, "X-Content-Type-Options") shouldBe listOf("nosniff")
        }

        @Test
        fun `ssl disabled sends no transport declaration`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.apiHost, path = "/api/v1/info")

            headerValues(response, "Strict-Transport-Security").shouldBeEmpty()
        }

        @Test
        fun `a page of a tenant carries no headers of the platform`() {
            val pageData =
                Path.of(
                    ModelConstants.pageDataDir(
                        pagesRoot.toString(),
                        TenantResourceId("tenant-2"),
                        EnvironmentResourceId("environment-2"),
                        ServiceResourceId("service-2"),
                    ),
                )
            Files.createDirectories(pageData)
            Files.writeString(pageData.resolve("index.html"), "<h1>globex</h1>")

            caddyManager.updateApps(
                caddyProxyManager.config(
                    listOf(
                        CaddyProxyManager.Page(
                            "globex",
                            "www",
                            "default",
                            TenantResourceId("tenant-2"),
                            EnvironmentResourceId("environment-2"),
                            ServiceResourceId("service-2"),
                            emptyList(),
                            default = true,
                            deployed = true,
                        ),
                    ),
                ),
            )

            val response = get(caddy.host, caddy.getMappedPort(80), host = "www.globex.proxy-test.local", path = "/")

            response shouldContain "<h1>globex</h1>"
            headerValues(response, "X-Frame-Options").shouldBeEmpty()
            headerValues(response, "Referrer-Policy").shouldBeEmpty()
        }

        /**
         * The values a response carries under [name], in order. Read from the head alone, and one
         * entry per line, so a header sent twice is visible as two entries.
         */
        private fun headerValues(
            response: String,
            name: String,
        ): List<String> =
            response
                .substringBefore("\r\n\r\n")
                .lines()
                .mapNotNull { line ->
                    line.substringBefore(":").trim().takeIf { it.equals(name, ignoreCase = true) }?.let {
                        line.substringAfter(":").trim()
                    }
                }

        /** Minimal HTTP/1.1 GET over a raw socket, so the `Host` header can be set freely. */
        private fun get(
            address: String,
            port: Int,
            host: String,
            path: String,
            headers: Map<String, String> = emptyMap(),
        ): String =
            Socket(address, port).use { socket ->
                val head =
                    buildString {
                        append("GET $path HTTP/1.1\r\n")
                        append("Host: $host\r\n")
                        headers
                            .filterKeys { !it.equals("host", ignoreCase = true) }
                            .forEach { (name, value) -> append("$name: $value\r\n") }
                        append("Connection: close\r\n\r\n")
                    }
                socket.getOutputStream().write(head.toByteArray())
                socket.getInputStream().bufferedReader().use(BufferedReader::readText)
            }

        /** Signs a bucket listing the way an S3 client does when [host] is its endpoint. */
        private fun signedS3Headers(
            host: String,
            path: String,
            credentials: PageCredentials,
        ): Map<String, String> =
            AwsV4HttpSigner
                .create()
                .sign {
                    it
                        .identity(AwsCredentialsIdentity.create(credentials.accessKey, credentials.secretKey))
                        .request(
                            SdkHttpRequest
                                .builder()
                                .method(SdkHttpMethod.GET)
                                .protocol("http")
                                .host(host)
                                .encodedPath(path)
                                .appendRawQueryParameter("list-type", "2")
                                .build(),
                        ).payload(ContentStreamProvider { ByteArray(0).inputStream() })
                        .putProperty(AwsV4HttpSigner.SERVICE_SIGNING_NAME, "s3")
                        .putProperty(AwsV4HttpSigner.REGION_NAME, "local")
                        .putProperty(AwsV4FamilyHttpSigner.PAYLOAD_SIGNING_ENABLED, false)
                        .putProperty(AwsV4HttpSigner.DOUBLE_URL_ENCODE, false)
                        .putProperty(AwsV4HttpSigner.NORMALIZE_PATH, false)
                }.request()
                .headers()
                .mapValues { it.value.joinToString(",") }

        companion object {
            /** S3 storage root on the host, mounted into the caddy container. */
            private val pagesRoot: Path = Files.createTempDirectory("caddy-pages")

            /** The platform's static file directory on the host, mounted into the caddy container. */
            private val staticRoot: Path = Files.createTempDirectory("caddy-static")

            init {
                // exposed before the caddy container (and the application) start, so
                // proxied requests reach the host application from the very first push
                Testcontainers.exposeHostPorts(APPLICATION_PORT)
            }

            @Container
            @JvmStatic
            val caddy: GenericContainer<*> =
                caddyContainer(pagesRoot, accessToHost = true, staticRoot = staticRoot)
        }
    }
