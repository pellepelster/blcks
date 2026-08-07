package de.solidblocks.cloud.backend.pages

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.s3.S3Configuration
import io.kotest.assertions.withClue
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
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
 * security chain for the `/s3` path tree) and the application's `S3AccessConfig` callback, so the
 * `<tenant name>-<page service name>` bucket convention is exercised for real.
 */
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        PagesControllerIntegrationTest.S3TestConfiguration::class,
    ],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "solidblocks.s3.access-key=hugo-deploy-key",
        "solidblocks.s3.secret-key=hugo-deploy-secret",
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class PagesControllerIntegrationTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
    ) {
        // the shared test configuration excludes the security auto configuration, so the
        // S3 security chain needs the web security infrastructure enabled explicitly
        @TestConfiguration
        @EnableWebSecurity
        @Import(S3Configuration::class)
        class S3TestConfiguration

        @LocalServerPort
        var port: Int = 0

        private fun deploy(
            site: Path,
            timeoutSeconds: Long = 120,
        ): Pair<Int, String> {
            val process =
                ProcessBuilder("hugo", "deploy", "--target", "blcks")
                    .directory(site.toFile())
                    .redirectErrorStream(true)
                    .apply {
                        // override the AWS_* environment the build conventions inject
                        environment()["AWS_ACCESS_KEY_ID"] = ACCESS_KEY
                        environment()["AWS_SECRET_ACCESS_KEY"] = SECRET_KEY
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
                URL = "s3://$bucket?endpoint=http://localhost:$port/s3&region=local&use_path_style=true"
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
            val tenant = tenantsService.getByName(TenantName(tenantName), adminPermissions())!!

            val page =
                servicesService.createFromWizard(
                    tenant.id,
                    "pages",
                    "hugo-site",
                    emptyMap(),
                    ResourcePermissions.tenantPermissions(tenant.name),
                )
            page.type shouldBe "pages"

            // upload bucket convention: <tenant name>-<page service name>
            val bucket = "$tenantName-${page.name.name}"
            val site =
                hugoSite(
                    bucket,
                    mapOf(
                        "index.html" to "<h1>hello hugo</h1>",
                        "css/main.css" to "body { color: green }",
                    ),
                )

            val (exitCode, output) = deploy(site)
            withClue(output) { exitCode shouldBe 0 }

            // the deployed files were written to disk by the filesystem storage backend
            Files.readString(s3Root.resolve("$bucket/data/index.html")) shouldBe "<h1>hello hugo</h1>"
            Files.readString(s3Root.resolve("$bucket/data/css/main.css")) shouldBe "body { color: green }"
        }

        @Test
        fun `deploying to a bucket without a matching page service is rejected`() {
            val site = hugoSite("unknown-tenant-unknown-page", mapOf("index.html" to "<h1>nope</h1>"))

            val (exitCode, _) = deploy(site)

            exitCode shouldBe 1
            Files.exists(s3Root.resolve("unknown-tenant-unknown-page")).shouldBeFalse()
        }

        companion object {
            private const val ACCESS_KEY = "hugo-deploy-key"
            private const val SECRET_KEY = "hugo-deploy-secret"
            private val s3Root: Path = Files.createTempDirectory("pages-s3")

            @JvmStatic
            @DynamicPropertySource
            fun s3Properties(registry: DynamicPropertyRegistry) {
                registry.add("s3.root-dir") { s3Root.toString() }
            }
        }
    }
