package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.entities.TenantName
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PageCredentials
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.CONTAINER_PAGES_ROOT
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.caddyContainer
import de.solidblocks.cloud.controller.testsupport.rawHttpGet
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.s3.S3Configuration
import io.kotest.assertions.withClue
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * End to end: a created page service is published with `hugo deploy` (installed via
 * mise, see mise.toml) through the S3 compatible API, landing in the filesystem
 * storage backend. Uses the production S3 wiring ([S3Configuration], including its
 * security chain for the `/s3` path tree) and the application's `PageBucketAccessCallback`,
 * so the `<tenant name>-<environment name>-<page service name>` bucket convention and the per-page
 * credentials created with the service are exercised for real.
 */
@Tag("integration")
@Testcontainers
@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        PagesControllerIntegrationTest.S3TestConfiguration::class,
    ],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.main.allow-bean-definition-overriding=true",
        "solidblocks.root-domain=pages-test.local",
        "solidblocks.s3.data-dir-web=$CONTAINER_PAGES_ROOT",
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class PagesControllerIntegrationTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val caddyProxyManager: CaddyProxyManager,
        private val pagesService: PagesService,
        private val environmentService: de.solidblocks.cloud.backend.environment.EnvironmentService,
        private val deploymentService: DeploymentService,
    ) {
        // the shared test configuration excludes the security auto configuration, so the
        // S3 security chain needs the web security infrastructure enabled explicitly
        @TestConfiguration
        @EnableWebSecurity
        @Import(S3Configuration::class)
        class S3TestConfiguration {
            // replaces the mocked CaddyManager of the shared test configuration
            @Bean
            fun caddyManager(): CaddyManager = CaddyManager("http://${caddy.host}:${caddy.getMappedPort(2019)}")
        }

        @LocalServerPort
        var port: Int = 0

        private fun deploy(
            site: Path,
            credentials: PageCredentials,
            timeoutSeconds: Long = 120,
        ): Pair<Int, String> {
            val process =
                ProcessBuilder("hugo", "deploy", "--target", "blcks")
                    .directory(site.toFile())
                    .redirectErrorStream(true)
                    .apply {
                        // override the AWS_* environment the build conventions inject
                        environment()["AWS_ACCESS_KEY_ID"] = credentials.accessKey
                        environment()["AWS_SECRET_ACCESS_KEY"] = credentials.secretKey
                        environment()["AWS_REGION"] = "local"
                    }.start()
            val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
            process.waitFor(timeoutSeconds, TimeUnit.SECONDS).shouldBeTrue()
            return process.exitValue() to output
        }

        /** A minimal prebuilt hugo site deploying into [bucket] through the local S3 API. */
        private fun hugoSite(
            bucket: String,
            files: Map<String, String>,
        ): Path {
            val site = Files.createTempDirectory("hugo-site")
            Files.writeString(
                site.resolve("hugo.toml"),
                """
                baseURL = "http://$bucket.blcks.local/"
                title = "$bucket"

                [deployment]
                [[deployment.targets]]
                name = "blcks"
                URL = "s3://$bucket?endpoint=http://localhost:$port/s3&region=blcks&use_path_style=true"
                """.trimIndent(),
            )
            files.forEach { (path, content) ->
                val file = site.resolve("public").resolve(path)
                Files.createDirectories(file.parent)
                Files.writeString(file, content)
            }
            return site
        }

        @Test
        fun `unsigned s3 requests are rejected`() {
            val connection =
                URI("http://localhost:$port/s3/somebucket?list-type=2").toURL().openConnection() as HttpURLConnection

            connection.responseCode shouldBe 403
        }

        @Test
        fun `hugo deploy publishes a created page service to the s3 backed storage`() {
            val tenantName = randomName("tenant")
            tenantProvisioner.provision(tenantName, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(tenantName), adminPermissions())!!

            val page =
                serviceService.create(
                    tenant.id,
                    "pages",
                    "hugo-site",
                    emptyMap(),
                    ResourcePermissions.tenantPermissions(tenant.name),
                )
            page.type shouldBe "pages"

            // upload bucket convention: <tenant name>-<environment name>-<page service name>
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            val bucket = "$tenantName-${environment.name.name}-${page.name.name}"
            val site =
                hugoSite(
                    bucket,
                    mapOf(
                        "index.html" to "<h1>hello hugo</h1>",
                        "css/main.css" to "body { color: green }",
                    ),
                )

            // the keys the deploy signs with are minted by putting the page into the environment
            deploymentService.create(page.id, environment.id, null, ResourcePermissions.tenantPermissions(tenant.name))
            val credentials = pagesService.credentials(page.id, environment.id, adminPermissions())!!

            val (exitCode, output) = deploy(site, credentials)
            withClue(output) { exitCode shouldBe 0 }

            // the deployed files were written to disk by the filesystem storage backend,
            // below the page service's own id-keyed directory
            val pageData =
                Path.of(
                    ModelConstants.pageDataDir(
                        s3Root.toString(),
                        tenant.resourceId,
                        environment.resourceId,
                        page.resourceId,
                    ),
                )
            Files.readString(pageData.resolve("index.html")) shouldBe "<h1>hello hugo</h1>"
            Files.readString(pageData.resolve("css/main.css")) shouldBe "body { color: green }"

            // the page host serves an environment only once the page is rolled out there, and
            // creating a deployment triggers no reconciliation of its own
            deploymentService.create(page.id, environment.id, null, adminPermissions())
            caddyProxyManager.reconcile()

            // and they are served by caddy under <page>.<tenant>.<root-domain>, out of the
            // directory the environment the page is deployed in writes to
            val pageHost = caddyProxyManager.pageHost(tenantName, page.name.name)
            rawHttpGet(caddy.host, caddy.getMappedPort(80), pageHost, "/") shouldContain "<h1>hello hugo</h1>"
            rawHttpGet(caddy.host, caddy.getMappedPort(80), pageHost, "/css/main.css") shouldContain "body { color: green }"
        }

        /** Minimal HTTP/1.1 GET against caddy, so the `Host` header can be set freely. */
        @Test
        fun `deploying to a bucket without a matching page service is rejected`() {
            val site = hugoSite("unknown-tenant-unknown-page", mapOf("index.html" to "<h1>nope</h1>"))
            val before = storedPaths()

            val (exitCode, _) = deploy(site, PageCredentials("made-up-key", "made-up-secret"))

            exitCode shouldBe 1
            // a bucket that resolves to no page service never reaches the filesystem
            storedPaths() shouldBe before
        }

        /** Everything currently below the storage root, so a write shows up as a difference. */
        private fun storedPaths(): List<String> =
            Files.walk(s3Root).use { paths -> paths.map { s3Root.relativize(it).toString() }.sorted().toList() }

        companion object {
            private val s3Root: Path = Files.createTempDirectory("pages-s3")

            // caddy serves the pages from the very directory the S3 backend writes to
            @Container
            @JvmStatic
            val caddy: GenericContainer<*> =
                caddyContainer(s3Root)

            @JvmStatic
            @DynamicPropertySource
            fun s3Properties(registry: DynamicPropertyRegistry) {
                registry.add("solidblocks.s3.data-dir") { s3Root.toString() }
            }
        }
    }
