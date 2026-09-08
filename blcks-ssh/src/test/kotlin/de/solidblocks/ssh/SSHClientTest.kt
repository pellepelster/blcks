package de.solidblocks.ssh

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import java.time.Duration
import java.time.Instant

/**
 * The client is started in the constructor and the session opened after it, so a connect that
 * fails is the one path that leaves no instance to call [SSHClient.close] on. A machine that is
 * down is health checked every few seconds, which makes that the common path rather than the rare
 * one.
 */
class SSHClientTest {
    private val keyPair = SSHKeyUtils.ED25519.generate()

    /** A port nothing listens on: the socket is given up again, so the connect is refused at once. */
    private fun closedPort() = ServerSocket(0).use { it.localPort }

    /** The library names its nio pool after the client it belongs to, so its threads are countable. */
    private fun sshdThreads() = Thread.getAllStackTraces().keys.count { it.name.contains("sshd", ignoreCase = true) }

    @Test
    fun `a connect that fails leaves no client running`() {
        val before = sshdThreads()

        repeat(ATTEMPTS) {
            shouldThrow<Exception> {
                SSHClient(
                    host = "127.0.0.1",
                    keyPair = keyPair,
                    hostVerification = HostVerification.Unverified,
                    port = closedPort(),
                )
            }
        }

        // stop() returns once the client is closed, but the threads of its pool end a moment after
        val deadline = Instant.now().plus(SETTLE)
        while (sshdThreads() > before && Instant.now().isBefore(deadline)) {
            Thread.sleep(SETTLE_POLL_MILLIS)
        }

        sshdThreads() shouldBeLessThanOrEqual before
    }

    companion object {
        /** Enough that a client left behind per attempt stands out next to what already runs. */
        private const val ATTEMPTS = 5

        private val SETTLE: Duration = Duration.ofSeconds(10)

        private const val SETTLE_POLL_MILLIS = 50L
    }
}
