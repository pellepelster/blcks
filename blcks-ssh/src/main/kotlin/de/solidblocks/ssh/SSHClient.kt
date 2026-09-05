package de.solidblocks.ssh

import io.github.oshai.kotlinlogging.KotlinLogging
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.channel.ClientChannelEvent
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier
import org.apache.sshd.common.keyprovider.KeyIdentityProvider
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.common.util.net.SshdSocketAddress
import org.apache.sshd.core.CoreModuleProperties
import org.apache.sshd.scp.client.ScpClientCreator
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.OutputStream
import java.net.ServerSocket
import java.nio.file.Path
import java.security.KeyPair
import java.time.Duration
import java.util.*
import kotlin.time.Duration.Companion.minutes

/**
 * Passes writes through and turns [close] into a flush. sshd closes the streams it was handed
 * once a channel closes, and scp closes the one it downloads into - neither may close a stream
 * the caller is still assembling something in.
 */
private class NonClosingOutputStream(
    private val delegate: OutputStream,
) : OutputStream() {
    override fun write(byte: Int) = delegate.write(byte)

    override fun write(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ) = delegate.write(buffer, offset, length)

    override fun flush() = delegate.flush()

    override fun close() = delegate.flush()
}

/**
 * Keeps the first [limit] bytes written and drops the rest. What a failing command says first is
 * what went wrong with it and the rest is fallout, so a command that fails while writing megabytes
 * to stderr cannot fill the heap on its way to reporting one error message.
 */
private class HeadOutputStream(
    private val limit: Int,
) : OutputStream() {
    private val head = ByteArrayOutputStream()
    private var truncated = false

    override fun write(byte: Int) {
        if (head.size() < limit) head.write(byte) else truncated = true
    }

    override fun write(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ) {
        val room = limit - head.size()
        if (room <= 0) {
            truncated = true
            return
        }

        head.write(buffer, offset, minOf(room, length))
        if (length > room) truncated = true
    }

    fun text() = head.toString("UTF-8") + if (truncated) " [...]" else ""
}

class SSHClient(
    val host: String,
    val keyPair: KeyPair,
    val hostVerification: HostVerification,
    val username: String = "root",
    val port: Int = 22,
) : Closeable {
    private val logger = KotlinLogging.logger {}

    data class SSHCommandResult(
        val stdOut: String,
        val stdErr: String,
        val exitCode: Int,
    )

    /** What a command that streamed its stdout somewhere else leaves behind. */
    data class SSHStreamResult(
        val stdErr: String,
        val exitCode: Int,
    )

    init {
        logger.info { "creating SSH client for $host:$port" }
    }

    /**
     * The verifier of a pinned session, which keeps the key it turned down so that the failure can
     * be reported as [HostKeyMismatchException] rather than the library's generic one. Null when
     * there is no identity to pin, which is the one case that verifies nothing.
     */
    private val pinnedVerifier =
        when (hostVerification) {
            is HostVerification.Pinned -> RecordingPinnedKeyVerifier(hostVerification.hostKey)
            // The one place the check is skipped, and only for a machine blcks did not
            // provision - see [HostVerification.Unverified].
            HostVerification.Unverified -> null
        }

    val client =
        SshClient.setUpDefaultClient().also {
            it.serverKeyVerifier = pinnedVerifier ?: AcceptAllServerKeyVerifier.INSTANCE

            when (keyPair.keyType()) {
                KeyType.rsa -> {
                    it.signatureFactories =
                        listOf(
                            BuiltinSignatures.rsaSHA256,
                            BuiltinSignatures.rsaSHA512,
                        )
                }

                KeyType.ed25519 -> {
                    it.signatureFactories =
                        listOf(
                            BuiltinSignatures.ed25519,
                            BuiltinSignatures.sk_ssh_ed25519,
                        )
                }
            }
            it.keyIdentityProvider = KeyIdentityProvider.wrapKeyPairs(keyPair)
            // A command that runs long and says nothing - a backup, a restore, an upgrade - makes
            // the session look idle, and the default ten minutes would drop it out from under the
            // command still running on it. [command] carries the deadline that matters, per call,
            // so the session keeps no second one of its own.
            CoreModuleProperties.IDLE_TIMEOUT.set(it, Duration.ZERO)
            it.start()
        }

    val verifyTimeout = Duration.ofSeconds(10)

    /** How long [close] waits for the session to go; the client's own stop() carries its own. */
    private val closeTimeout = Duration.ofSeconds(10)

    var session =
        try {
            client.connect(username, host, port).verify(verifyTimeout).session.also {
                it.addPublicKeyIdentity(keyPair)
                it.auth().verify(verifyTimeout)
            }
        } catch (e: Exception) {
            // The verifier ran and turned the key down, so whatever the library raised on the way
            // out, the reason is the identity - say so in the type. See [HostKeyMismatchException].
            pinnedVerifier?.presentedKey?.let { throw HostKeyMismatchException(host, it) }
            throw e
        }

    fun download(file: String): ByteArray? {
        val creator = ScpClientCreator.instance()
        val scpClient = creator.createScpClient(session)
        return scpClient.downloadBytes(file)
    }

    /**
     * Streams [file] into [target] instead of onto the heap, for a file whose size is not known
     * to fit there.
     */
    fun download(
        file: String,
        target: OutputStream,
    ) {
        val creator = ScpClientCreator.instance()
        val scpClient = creator.createScpClient(session)
        scpClient.download(file, NonClosingOutputStream(target))
    }

    fun upload(
        localFile: Path,
        remoteFile: String,
    ) {
        val creator = ScpClientCreator.instance()
        val scpClient = creator.createScpClient(session)
        return scpClient.upload(localFile, remoteFile)
    }

    fun command(
        command: String,
        timeout: kotlin.time.Duration = 1.minutes,
    ): SSHCommandResult =
        ByteArrayOutputStream().use { stdOut ->
            val result = command(command, stdOut, timeout)
            SSHCommandResult(stdOut.toString("UTF-8"), result.stdErr, result.exitCode)
        }

    /**
     * Runs [command] and writes its stdout into [target] as it arrives, for output too large to
     * hold - a database dump, an archive. The channel's window is what applies back pressure, so
     * a [target] slower than the network slows the command down instead of buffering ahead of it.
     *
     * stderr is kept, bounded, and handed back: it is what a failing command has to say for
     * itself, and the caller needs it to explain a non-zero exit code.
     */
    fun command(
        command: String,
        target: OutputStream,
        timeout: kotlin.time.Duration = 1.minutes,
    ): SSHStreamResult {
        val stdErr = HeadOutputStream(STD_ERR_LIMIT)

        session.createExecChannel(command).use { channel ->
            channel.out = NonClosingOutputStream(target)
            channel.err = stdErr
            channel.open().verify(verifyTimeout)

            val events =
                channel.waitFor(
                    EnumSet.of(ClientChannelEvent.CLOSED),
                    timeout.inWholeMilliseconds,
                )

            // A command that outruns [timeout] leaves the channel open and its exit status
            // unset, so reading it would fail as a NullPointerException from inside kotlin's
            // platform-type unwrapping - saying nothing about the command or the timeout.
            if (!events.contains(ClientChannelEvent.CLOSED)) {
                error("ssh command '$command' on $host did not finish within $timeout")
            }

            // Closed is what makes the bytes complete: sshd has flushed everything the command
            // wrote into [target] by the time this returns, so a caller may close its entry.
            val exitStatus =
                channel.exitStatus
                    ?: error("ssh command '$command' on $host closed without an exit status")

            return SSHStreamResult(stdErr.text(), exitStatus)
        }
    }

    fun findAvailablePort(): Int {
        ServerSocket(0).use { socket ->
            return socket.localPort
        }
    }

    /**
     * Forwards [remotePort] for as long as [block] runs, and hands it the local port it landed on.
     *
     * Nothing is caught: a forward that cannot be set up and a [block] that fails through one are
     * different stories, and the caller is told which of them happened.
     */
    fun <T> forwardPort(
        remotePort: Int,
        localPort: Int? = null,
        block: (Int) -> T,
    ): T {
        val port = localPort ?: findAvailablePort()
        return session.createLocalPortForwardingTracker(port, SshdSocketAddress("localhost", remotePort)).use {
            block(port)
        }
    }

    /**
     * As [forwardPort], but [block] is handed a null port when the forward could not be set up, so
     * a caller turning that into an error type of its own does not have to catch.
     *
     * Only setting the forward up is guarded: an exception out of [block] belongs to [block] and is
     * passed on, because reporting it by calling [block] a second time would repeat whatever it had
     * already done by then.
     */
    suspend fun <T> portForward(
        remotePort: Int,
        localPort: Int? = null,
        block: suspend (Int?) -> T,
    ): T {
        val port = localPort ?: findAvailablePort()

        val tracker =
            try {
                session.createLocalPortForwardingTracker(port, SshdSocketAddress("localhost", remotePort))
            } catch (e: Exception) {
                logger.warn(e) { "could not forward port $remotePort of $host" }
                return block.invoke(null)
            }

        return tracker.use { block.invoke(port) }
    }

    /**
     * The counterpart of the `start()` the client was created with, and it waits.
     *
     * `close()` on either of these hands back a future rather than doing the work, so a caller
     * that only calls it leaves the client's nio reader to finish a read whose executor is already
     * gone - which surfaces, on a thread nobody is waiting on, as an `IllegalStateException:
     * Executor has been shut down`. `stop()` is `close(true).await(...)`, so what it leaves behind
     * is nothing.
     */
    override fun close() {
        session.close(true).await(closeTimeout)
        client.stop()
    }

    companion object {
        /** Enough for the error a command failed with, and for a little of what followed it. */
        const val STD_ERR_LIMIT = 8 * 1024
    }
}

fun SSHClient.ensureCommand(command: String): String {
    val result = this.command(command)

    if (result.exitCode != 0) {
        throw RuntimeException("command '$command' returned with code ${result.exitCode}")
    }

    return result.stdOut
}
