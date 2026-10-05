package de.solidblocks.infra.test.cli

import de.solidblocks.utils.runProcess
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.format.DateTimeFormatter

object BlcksCli {
    const val LOCAL_PORT = 8080

    const val LOCAL_API_URL = "http://localhost:$LOCAL_PORT"

    const val ENVIRONMENT = "local"

    private var built: Path? = null

    @Synchronized
    fun ensureBuilt(): Path {
        built?.let { return it }

        val cliDir = cliDir()
        val binary = cliDir.resolve("build/blcks-cli")
        check(Files.isDirectory(cliDir.resolve("internal/api"))) {
            "the cli's generated api client is missing, run `mise run dev:generate` first"
        }

        Files.createDirectories(binary.parent)
        val tmp = Files.createTempFile(binary.parent, "blcks-cli-", ".tmp")
        try {
            val result = runProcess(listOf("go", "build", "-o", tmp.toString(), "."), directory = cliDir.toFile())
            check(result.exitCode == 0) { "building the cli in $cliDir failed (exit ${result.exitCode})" }
            Files.move(tmp, binary, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(tmp)
        }

        return binary.also { built = it }
    }

    private fun cliDir(): Path {
        var dir: Path? = Path.of(System.getProperty("user.dir")).toAbsolutePath()
        while (dir != null) {
            val candidate = dir.resolve("blcks-cli")
            if (Files.isRegularFile(candidate.resolve("go.mod"))) return candidate
            dir = dir.parent
        }
        error("blcks-cli not found above ${System.getProperty("user.dir")}")
    }
}

data class BlcksCliResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
) {
    fun successful(): BlcksCliResult {
        check(exitCode == 0) { "the cli left with $exitCode: $stderr" }
        return this
    }
}

class BlcksCliSession(
    private val token: () -> String,
    private val configHome: Path = Files.createTempDirectory("blcks-cli-config"),
) {
    private val binary = BlcksCli.ensureBuilt()

    fun json(vararg arguments: String): BlcksCliResult = run(*arguments, "--format", "json")

    fun run(vararg arguments: String): BlcksCliResult {
        writeSession()

        val result =
            runProcess(
                listOf(binary.toString()) + arguments + listOf("--config-home", configHome.toString()),
                environment = mapOf("BLCKS_ENV" to BlcksCli.ENVIRONMENT),
            )
        return BlcksCliResult(result.exitCode, result.stdout, result.stderr)
    }

    private fun writeSession() {
        Files.createDirectories(configHome)

        val expires = DateTimeFormatter.ISO_INSTANT.format(Instant.now().plusSeconds(EXPIRY_SECONDS))
        Files.writeString(
            configHome.resolve("tokens.json"),
            """{"${BlcksCli.LOCAL_API_URL}":{"accessToken":"${token()}","expires":"$expires"}}""",
        )
    }

    companion object {
        private const val EXPIRY_SECONDS = 300L
    }
}
