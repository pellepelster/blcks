package de.solidblocks.ssh

import io.github.oshai.kotlinlogging.KotlinLogging
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.channel.ClientChannelEvent
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier
import org.apache.sshd.common.io.nio2.Nio2ServiceFactoryFactory
import org.apache.sshd.common.keyprovider.KeyIdentityProvider
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.common.util.net.SshdSocketAddress
import org.apache.sshd.core.CoreModuleProperties
import org.apache.sshd.scp.client.ScpClientCreator
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.OutputStream
import java.nio.file.Path
import java.security.KeyPair
import java.time.Duration
import java.util.*
import kotlin.time.Duration.Companion.minutes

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

    data class SSHStreamResult(
        val stdErr: String,
        val exitCode: Int,
    )

    init {
        logger.info { "creating SSH client for $host:$port" }
    }

    private val pinnedVerifier =
        when (hostVerification) {
            is HostVerification.Pinned -> RecordingPinnedKeyVerifier(hostVerification.hostKey)
            HostVerification.Unverified -> null
        }

    val client =
        SshClient.setUpDefaultClient().also {
            it.ioServiceFactoryFactory = Nio2ServiceFactoryFactory(SshNioExecutor)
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
            CoreModuleProperties.IDLE_TIMEOUT.set(it, Duration.ZERO)
            it.start()
        }

    val verifyTimeout = Duration.ofSeconds(10)

    private val closeTimeout = Duration.ofSeconds(10)

    var session =
        try {
            client.connect(username, host, port).verify(verifyTimeout).session.also {
                it.addPublicKeyIdentity(keyPair)
                it.auth().verify(verifyTimeout)
            }
        } catch (e: Exception) {
            runCatching { client.close(false).await(closeTimeout) }
            pinnedVerifier?.presentedKey?.let { throw HostKeyMismatchException(host, it) }
            throw e
        }

    fun download(file: String): ByteArray? {
        val creator = ScpClientCreator.instance()
        val scpClient = creator.createScpClient(session)
        return scpClient.downloadBytes(file)
    }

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

            if (!events.contains(ClientChannelEvent.CLOSED)) {
                error("ssh command '$command' on $host did not finish within $timeout")
            }

            val exitStatus =
                channel.exitStatus
                    ?: error("ssh command '$command' on $host closed without an exit status")

            return SSHStreamResult(stdErr.text(), exitStatus)
        }
    }

    private fun openForward(
        remotePort: Int,
        localPort: Int?,
    ) = session.createLocalPortForwardingTracker(
        SshdSocketAddress("localhost", localPort ?: 0),
        SshdSocketAddress("localhost", remotePort),
    )

    fun <T> forwardPort(
        remotePort: Int,
        localPort: Int? = null,
        block: (Int) -> T,
    ): T =
        openForward(remotePort, localPort).use {
            block(it.boundAddress.port)
        }

    suspend fun <T> portForward(
        remotePort: Int,
        localPort: Int? = null,
        block: suspend (Int?) -> T,
    ): T {
        val tracker =
            try {
                openForward(remotePort, localPort)
            } catch (e: Exception) {
                logger.warn(e) { "could not forward port $remotePort of $host" }
                return block.invoke(null)
            }

        return tracker.use { block.invoke(it.boundAddress.port) }
    }

    override fun close() {
        session.close(true).await(closeTimeout)
        client.close(false).await(closeTimeout)
    }

    companion object {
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
