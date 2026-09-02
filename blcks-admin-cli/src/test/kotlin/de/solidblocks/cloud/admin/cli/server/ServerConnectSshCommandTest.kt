package de.solidblocks.cloud.admin.cli.server

import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.testing.test
import de.solidblocks.cloud.admin.cli.Blcks
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class ServerConnectSshCommandTest {
    private fun cli(
        hasTerminal: Boolean = true,
        launch: (List<String>) -> Int,
    ) = Blcks().subcommands(
        ServerCommand().subcommands(ServerConnectCommand().subcommands(ServerConnectSshCommand(launch) { hasTerminal })),
    )

    private fun MockWebServer.args(vararg rest: String) = listOf("--api-url", url("/").toString().trimEnd('/'), "--token", "t") + rest

    @Test
    fun `runs ssh against a config that only lives while ssh does`() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {"name":"web-1","host":"192.0.2.10","user":"debian","privateKey":"the-private-key",
                        "hostPublicKey":"ssh-ed25519 AAAAhostkey"}
                        """.trimIndent(),
                    ),
            )
            var configFile: Path? = null

            val result =
                cli { command ->
                    command[0] shouldBe "ssh"
                    command[1] shouldBe "-F"
                    command[3] shouldBe "web-1"
                    configFile = Path.of(command[2])
                    // the key is there for ssh to read, and so is the machine's identity
                    Files.readString(configFile!!.resolveSibling("id")) shouldBe "the-private-key"
                    Files.readString(configFile.resolveSibling("known_hosts")) shouldBe
                        "192.0.2.10 ssh-ed25519 AAAAhostkey" + System.lineSeparator()
                    0
                }.test(server.args("server", "connect", "ssh", "web-1"))

            result.statusCode shouldBe 0
            server.takeRequest().path shouldBe "/api/v1/admin/servers/web-1/ssh"
            // and gone once it exited
            Files.exists(configFile!!.parent) shouldBe false
        }
    }

    @Test
    fun `exits with ssh's own exit code`() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {"name":"web-1","host":"192.0.2.10","user":"debian","privateKey":"the-private-key",
                        "hostPublicKey":"ssh-ed25519 AAAAhostkey"}
                        """.trimIndent(),
                    ),
            )

            cli { 255 }.test(server.args("server", "connect", "ssh", "web-1")).statusCode shouldBe 255
        }
    }

    @Test
    fun `refuses to start ssh with no terminal to inherit`() {
        MockWebServer().use { server ->
            val result =
                cli(hasTerminal = false) { error("ssh must not start") }
                    .test(server.args("server", "connect", "ssh", "web-1"))

            result.statusCode shouldBe 1
            result.stderr shouldContain "no terminal attached"
            server.requestCount shouldBe 0
        }
    }

    @Test
    fun `refuses a server that cannot be reached yet without starting ssh`() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"name":"web-1","host":null,"user":null,"privateKey":null,"hostPublicKey":null}"""),
            )

            val result = cli { error("ssh must not start") }.test(server.args("server", "connect", "ssh", "web-1"))

            result.statusCode shouldBe 1
            result.stderr shouldContain "server 'web-1' cannot be reached yet"
        }
    }
}
