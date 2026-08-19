package de.solidblocks.s3

import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.s3.storage.S3BucketPathResolver
import de.solidblocks.storage.BlobPath
import io.kotest.assertions.withClue
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * Exercises the real client (gocloud.dev `s3blob`) putting objects over keys that already exist: the
 * second deploy uses `--force` so every key is re-uploaded rather than skipped by hugo's md5
 * comparison. Needs the `hugo` binary on the PATH (managed by mise).
 */
@Tag("integration")
@SpringBootTest(classes = [HugoDeployIntegrationTest.TestApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HugoDeployIntegrationTest {
    @SpringBootApplication
    @Import(S3Configuration::class)
    class TestApplication {
        @Bean
        fun s3BucketPathResolver() =
            S3BucketPathResolver { bucket ->
                BlobPath(TenantResourceId("tenant1"), listOf(ServiceResourceId("service1")), listOf(bucket))
            }

        @Bean
        fun s3AccessCallback(): S3AccessCallback =
            object : S3AccessCallback {
                override fun resolveSecretKey(
                    accessKeyId: String,
                    bucket: String?,
                ) = if (accessKeyId == ACCESS_KEY_ID) SECRET_KEY else null

                override fun checkAccess(
                    accessKeyId: String,
                    bucket: String,
                    operation: S3Operation,
                    key: String?,
                ) = S3AccessResult.GRANTED
            }
    }

    @LocalServerPort
    var port: Int = 0

    @TempDir
    lateinit var site: Path

    // explicit static credentials so the AWS_* env vars injected by the build conventions are never picked up
    private fun client(): S3Client =
        S3Client
            .builder()
            .endpointOverride(URI.create("http://localhost:$port/s3"))
            .region(Region.US_EAST_1)
            .forcePathStyle(true)
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(ACCESS_KEY_ID, SECRET_KEY)))
            .build()

    @Test
    fun `hugo deploy over an already deployed site re-uploads every existing key`() {
        writeSite("first deploy")
        buildAndDeploy()

        String(client().getObject { it.bucket(BUCKET).key("index.html") }.readAllBytes()) shouldContain "first deploy"

        // the marker change re-renders index.html; --force re-uploads the unchanged keys too,
        // so every object is a putObject over an existing file
        writeSite("second deploy")
        buildAndDeploy("--force")

        val listed = client().listObjectsV2 { it.bucket(BUCKET) }.contents().map { it.key() }
        withClue(listed) { listed.contains("index.html").shouldBeTrue() }
        String(client().getObject { it.bucket(BUCKET).key("index.html") }.readAllBytes()) shouldContain "second deploy"
    }

    private fun writeSite(marker: String) {
        Files.writeString(
            site.resolve("hugo.toml"),
            """
            baseURL = '/'
            title = 'hugo deploy integration test'

            [deployment]
            [[deployment.targets]]
            name = "blcks"
            URL = "s3://$BUCKET?endpoint=http://localhost:$port/s3&region=blcks&use_path_style=true"
            """.trimIndent(),
        )

        Files.createDirectories(site.resolve("layouts"))
        Files.writeString(site.resolve("layouts").resolve("index.html"), "<h1>{{ .Title }}</h1>{{ .Content }}")

        Files.createDirectories(site.resolve("content"))
        Files.writeString(
            site.resolve("content").resolve("_index.md"),
            """
            ---
            title: $marker
            ---

            $marker
            """.trimIndent(),
        )
    }

    private fun buildAndDeploy(vararg deployFlags: String) {
        execute("hugo")
        execute("hugo", "deploy", "--target", "blcks", *deployFlags)
    }

    private fun execute(vararg command: String) {
        val process =
            ProcessBuilder(*command)
                .directory(site.toFile())
                .redirectErrorStream(true)
                .apply {
                    // hugo signs with the AWS environment; the build conventions populate it
                    // with real credentials, so they are overwritten rather than added to
                    environment()["AWS_ACCESS_KEY_ID"] = ACCESS_KEY_ID
                    environment()["AWS_SECRET_ACCESS_KEY"] = SECRET_KEY
                    environment()["AWS_REGION"] = "blcks"
                }.start()

        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        withClue("'${command.joinToString(" ")}' did not finish within ${TIMEOUT_SECONDS}s") {
            process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS).shouldBeTrue()
        }
        withClue(output) { process.exitValue() shouldBe 0 }
    }

    companion object {
        private const val ACCESS_KEY_ID = "hugo-test-key"
        private const val SECRET_KEY = "hugo-test-secret"
        private const val BUCKET = "hugobucket"

        private const val TIMEOUT_SECONDS = 120L

        private val rootDir: File = Files.createTempDirectory("s3-hugo-deploy-test").toFile()

        @JvmStatic
        @DynamicPropertySource
        fun s3Properties(registry: DynamicPropertyRegistry) {
            registry.add("solidblocks.s3.data-dir") { rootDir.absolutePath }
        }
    }

    @AfterAll
    fun cleanup() {
        rootDir.deleteRecursively()
    }
}
