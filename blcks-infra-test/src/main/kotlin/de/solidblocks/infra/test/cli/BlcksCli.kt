package de.solidblocks.infra.test.cli

import de.solidblocks.utils.runProcess
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * The blcks CLI as a test drives it: the real binary, built from source, so a test covers what a
 * person runs rather than the calls the CLI is supposed to make.
 *
 * Built here rather than by the gradle build for the reason the java-spring example is: a
 * generative step must stay out of `check`, and a test that needs the binary asks for it.
 */
object BlcksCli {
    /**
     * The port the api has to answer on for the CLI to reach it.
     *
     * Which installation the CLI reaches is a closed set - `BLCKS_ENV` names one of prod, test and
     * local, and there is deliberately no url flag, see the CLI's `internal/environment`. So a test
     * that drives the CLI serves its api where `local` says it is, instead of telling the CLI where
     * to look. It follows that such a test cannot run while the local stack's own controller has
     * the port.
     */
    const val LOCAL_PORT = 8080

    /** What `BLCKS_ENV=local` resolves to, and the key a stored session is filed under. */
    const val LOCAL_API_URL = "http://localhost:$LOCAL_PORT"

    /** The installation every run reaches; see [LOCAL_PORT]. */
    const val ENVIRONMENT = "local"

    // set after the first build in this jvm; later callers reuse that binary
    private var built: Path? = null

    /**
     * The binary built from the current source. The first call in a JVM always runs `go build`,
     * so a test never drives a binary left from older source; the go build cache keeps this fast
     * when nothing changed.
     *
     * The generated API client is not in git, so `mise run dev:generate` has to have run once.
     */
    @Synchronized
    fun ensureBuilt(): Path {
        built?.let { return it }

        val cliDir = cliDir()
        val binary = cliDir.resolve("build/blcks-cli")
        check(Files.isDirectory(cliDir.resolve("internal/api"))) {
            "the cli's generated api client is missing, run `mise run dev:generate` first"
        }

        // Test JVMs in other forks can run the binary while this one builds, and the lock here is
        // per JVM only. So build to a file of its own and rename it into place: a running binary
        // keeps its old inode, and no fork sees a half-written file.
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

    // tests run with the module directory as their working directory, so the cli is found by
    // walking up to whatever directory holds it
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

/** What one run of the CLI wrote, and the code it left with. */
data class BlcksCliResult(
    val exitCode: Int,
    /** What the command answered. Only this, so a test can parse it as the CLI promises. */
    val stdout: String,
    /** Everything else the command said: its notes, its warnings and its errors. */
    val stderr: String,
) {
    /** Fails with what the CLI itself said, which is what a test needs to read. */
    fun successful(): BlcksCliResult {
        check(exitCode == 0) { "the cli left with $exitCode: $stderr" }
        return this
    }
}

/**
 * A signed-in CLI: a configuration directory of its own, and a session written into it before
 * every run.
 *
 * The token is minted per run rather than once, for the same reason the api client mints one per
 * request: a test runs for as long as a machine takes to come up, and a token minted at the start
 * would be spent long before the end.
 *
 * @param token mints an access token for the tenant this CLI acts as.
 * @param configHome where the session is kept; a directory of its own per test, never a person's.
 */
class BlcksCliSession(
    private val token: () -> String,
    private val configHome: Path = Files.createTempDirectory("blcks-cli-config"),
) {
    private val binary = BlcksCli.ensureBuilt()

    /**
     * Runs the CLI with [arguments] and hands back what it wrote. The answer is asked for as json,
     * so a test reads the response of the API rather than the columns a person reads.
     */
    fun json(vararg arguments: String): BlcksCliResult = run(*arguments, "--format", "json")

    /** Runs the CLI with [arguments], in the installation the api of the test answers as. */
    fun run(vararg arguments: String): BlcksCliResult {
        writeSession()

        val result =
            runProcess(
                listOf(binary.toString()) + arguments + listOf("--config-home", configHome.toString()),
                environment = mapOf("BLCKS_ENV" to BlcksCli.ENVIRONMENT),
            )
        return BlcksCliResult(result.exitCode, result.stdout, result.stderr)
    }

    /**
     * Writes the token where the CLI keeps its sessions, which is how a test signs in without the
     * browser half of the device flow.
     *
     * Written as text rather than through a json library: a signed token is base64url and dots, so
     * there is nothing in it to escape.
     */
    private fun writeSession() {
        Files.createDirectories(configHome)

        val expires = DateTimeFormatter.ISO_INSTANT.format(Instant.now().plusSeconds(EXPIRY_SECONDS))
        Files.writeString(
            configHome.resolve("tokens.json"),
            """{"${BlcksCli.LOCAL_API_URL}":{"accessToken":"${token()}","expires":"$expires"}}""",
        )
    }

    companion object {
        /**
         * How long the stored session says it is good for. The CLI refuses a token inside a minute
         * of its expiry and would refresh it, which has no provider to reach here - so this is
         * comfortably longer than any one command takes.
         */
        private const val EXPIRY_SECONDS = 300L
    }
}
