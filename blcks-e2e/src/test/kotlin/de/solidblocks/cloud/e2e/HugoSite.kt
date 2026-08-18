package de.solidblocks.cloud.e2e

import io.kotest.assertions.withClue
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import kotlin.io.path.name

/** What the page's publish tab hands a user to point `hugo deploy` at their bucket. */
data class PublishTarget(
    val bucket: String,
    val endpoint: String,
    val accessKey: String,
    val secretKey: String,
)

/**
 * The repository's example site (contrib/pages/hugo), built and published to a page
 * service's bucket the way the console tells a user to: a `blcks` deployment target
 * plus the page's S3 credentials in the AWS environment.
 *
 * The site is copied to a temporary directory rather than built in place, so a run
 * neither depends on nor leaves behind anything in the working copy. [title] is
 * written into both the site title and the home page's front matter, which makes it
 * the marker a test asserts on once the page is served.
 */
class HugoSite(
    private val title: String,
) {
    private val directory: Path = copyExampleSite()

    /** Builds the site and uploads it to [target]'s bucket. */
    fun publish(target: PublishTarget) {
        writeConfiguration(target)
        writeHomePage()

        execute("hugo")
        execute(
            "hugo",
            "deploy",
            "--target",
            DEPLOYMENT_TARGET,
            // hugo takes the S3 credentials from the AWS environment, which the build
            // conventions already populate from `pass` - those would be signed with
            // instead of the page's, so they are overwritten rather than added to.
            variables =
                mapOf(
                    "AWS_ACCESS_KEY_ID" to target.accessKey,
                    "AWS_SECRET_ACCESS_KEY" to target.secretKey,
                    "AWS_REGION" to REGION,
                ),
        )
    }

    private fun writeConfiguration(target: PublishTarget) {
        Files.writeString(
            directory.resolve("hugo.toml"),
            """
            baseURL = '/'
            languageCode = 'en-us'
            title = '$title'

            [deployment]
            [[deployment.targets]]
            name = "$DEPLOYMENT_TARGET"
            URL = "s3://${target.bucket}?endpoint=${target.endpoint}&region=$REGION&use_path_style=true"
            """.trimIndent(),
        )
    }

    private fun writeHomePage() {
        Files.writeString(
            directory.resolve("content").resolve("_index.md"),
            """
            ---
            title: $title
            ---

            Published by the blcks pages e2e test.
            """.trimIndent(),
        )
    }

    /** Runs [command] in the site directory, failing the test with its output. */
    private fun execute(
        vararg command: String,
        variables: Map<String, String> = emptyMap(),
    ) {
        val process =
            ProcessBuilder(*command)
                .directory(directory.toFile())
                .redirectErrorStream(true)
                .apply { environment().putAll(variables) }
                .start()

        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        withClue("'${command.joinToString(" ")}' did not finish within ${TIMEOUT_SECONDS}s") {
            process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS).shouldBeTrue()
        }
        withClue(output) { process.exitValue() shouldBe 0 }
    }

    /** Copies the example site, leaving behind whatever a previous local build produced. */
    private fun copyExampleSite(): Path {
        val site = Files.createTempDirectory("blcks-e2e-hugo")

        Files.walk(EXAMPLE_SITE).use { paths ->
            paths.forEach { source ->
                val relative = EXAMPLE_SITE.relativize(source)
                if (relative.any { it.name in BUILD_ARTIFACTS }) {
                    return@forEach
                }

                val target = site.resolve(relative.toString())
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target)
                } else {
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }

        return site
    }

    companion object {
        /** Relative to the module directory, which is the test JVM's working directory. */
        private val EXAMPLE_SITE: Path = Path.of("..", "contrib", "pages", "hugo")

        /** Outputs of a local `hugo` run in the example site; the copy is built from scratch. */
        private val BUILD_ARTIFACTS = setOf("public", ".hugo_build.lock")

        /** Name of the deployment target, as the console's publish snippet spells it. */
        private const val DEPLOYMENT_TARGET = "blcks"

        /** Region the blcks S3 endpoint is addressed under; it has only this one. */
        private const val REGION = "blcks"

        private const val TIMEOUT_SECONDS = 120L
    }
}
