package de.solidblocks.infra.test.ssh

import de.solidblocks.infra.test.command.CommandResult
import de.solidblocks.infra.test.output.OutputLine
import de.solidblocks.infra.test.output.OutputType
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import java.io.Closeable
import java.nio.file.Path
import java.security.KeyPair
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime

class SshCommandManager(
    val host: String,
    val keyPair: KeyPair,
    val hostVerification: HostVerification,
    val username: String = "root",
    val port: Int = 22,
) : Closeable {
    val sshClient = SSHClient(host, keyPair, hostVerification, username, port)

    /** [timeout] is per command: a slow one - a backup, a restore - says so rather than taking the default. */
    @OptIn(ExperimentalTime::class)
    fun sshCommand(
        command: String,
        timeout: Duration = 1.minutes,
    ): CommandResult<OutputLine> {
        val start = Clock.System.now()
        val result = sshClient.command(command, timeout)
        val end = Clock.System.now()

        val output =
            result.stdOut.lines().map { line -> OutputLine(line, OutputType.STDOUT) } +
                result.stdErr.lines().map { line -> OutputLine(line, OutputType.STDERR) }

        return CommandResult(
            result.exitCode,
            end.minus(start),
            output,
        )
    }

    fun download(file: String) = sshClient.download(file)

    fun upload(
        localFile: Path,
        remoteFile: String,
    ) = sshClient.upload(localFile, remoteFile)

    override fun close() {
        sshClient.close()
    }
}
