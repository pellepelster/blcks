package de.solidblocks.cloud.admin.cli.server

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.arguments.argument
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

/**
 * Opens a shell on a server with the key the controller holds for it. The key and the ssh config
 * live in a temporary directory while the ssh process runs, and the command's exit code is ssh's
 * own. [launch] runs the process and is swapped out by tests alone.
 *
 * ssh inherits this process' terminal, and without one it reads an immediate end of input and
 * exits, so [hasTerminal] refuses up front and says why.
 */
class ServerConnectSshCommand(
    private val launch: (List<String>) -> Int = ::runInheritingTerminal,
    private val hasTerminal: () -> Boolean = { System.console() != null },
) : CliktCommand(name = "ssh", help = "Open an ssh shell on a server") {
    private val context by requireObject<CliContext>()

    private val serverName by argument("server_name", help = "Name of the server")

    override fun run() {
        if (!hasTerminal()) {
            throw CliktError(
                "no terminal attached, ssh needs one: run blcks from a terminal without redirecting its input or output " +
                    "(via `mise admin-cli`, not `gradlew run`)",
            )
        }

        val response = callApi { context.api.admin.adminServerSsh(serverName) }
        val host = response.host
        val user = response.user
        val privateKey = response.privateKey
        val hostPublicKey = response.hostPublicKey
        if (host == null || user == null || privateKey == null || hostPublicKey == null) {
            throw CliktError("server '${response.name}' cannot be reached yet: it has no address or no key installed")
        }

        val exitCode =
            SshSession.create(response.name, host, user, privateKey, hostPublicKey).use { session ->
                launch(session.command())
            }

        if (exitCode != 0) {
            throw ProgramResult(exitCode)
        }
    }
}

private fun runInheritingTerminal(command: List<String>): Int = ProcessBuilder(command).inheritIO().start().waitFor()
