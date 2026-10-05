package de.solidblocks.cloud.e2e

import io.kotest.assertions.withClue
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import kotlin.io.path.name

data class PublishTarget(
    val bucket: String,
    val endpoint: String,
    val accessKey: String,
    val secretKey: String,
)

class HugoSite(
    private val title: String,
) {
    private val directory: Path = copyExampleSite()

    fun publish(target: PublishTarget) {
        writeConfiguration(target)
        writeHomePage()

        execute("hugo")
        execute(
            "hugo",
            "deploy",
            "--target",
            DEPLOYMENT_TARGET,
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
        private val EXAMPLE_SITE: Path = Path.of("..", "contrib", "pages", "hugo")

        private val BUILD_ARTIFACTS = setOf("public", ".hugo_build.lock")

        private const val DEPLOYMENT_TARGET = "blcks"

        private const val REGION = "blcks"

        private const val TIMEOUT_SECONDS = 120L
    }
}
