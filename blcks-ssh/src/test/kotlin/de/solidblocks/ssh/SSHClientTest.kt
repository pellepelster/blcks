package de.solidblocks.ssh

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import java.time.Duration
import java.time.Instant

class SSHClientTest {
    private val keyPair = SSHKeyUtils.ED25519.generate()

    private fun closedPort() = ServerSocket(0).use { it.localPort }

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

        val deadline = Instant.now().plus(SETTLE)
        while (sshdThreads() > before && Instant.now().isBefore(deadline)) {
            Thread.sleep(SETTLE_POLL_MILLIS)
        }

        sshdThreads() shouldBeLessThanOrEqual before
    }

    companion object {
        private const val ATTEMPTS = 5

        private val SETTLE: Duration = Duration.ofSeconds(10)

        private const val SETTLE_POLL_MILLIS = 50L
    }
}
