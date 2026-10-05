package de.solidblocks.ssh

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.apache.sshd.common.keyprovider.KeyPairProvider
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.forward.AcceptAllForwardingFilter
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SSHClientPortForwardTest {
    private val keyPair = SSHKeyUtils.RSA.generate()

    private lateinit var sshd: SshServer

    private lateinit var target: ServerSocket

    private val hostKey = SSHKeyUtils.RSA.generate()

    @BeforeEach
    fun setUp() {
        target = ServerSocket(0)

        sshd =
            SshServer.setUpDefaultServer().apply {
                host = "127.0.0.1"
                port = 0
                keyPairProvider = KeyPairProvider.wrap(hostKey)
                setPublickeyAuthenticator { _, _, _ -> true }
                forwardingFilter = AcceptAllForwardingFilter.INSTANCE
                start()
            }
    }

    @AfterEach
    fun tearDown() {
        sshd.stop(true)
        target.close()
    }

    private fun client() =
        SSHClient(
            host = "127.0.0.1",
            port = sshd.port,
            keyPair = keyPair,
            hostVerification = HostVerification.Unverified,
        )

    @Test
    fun `forwards opened at the same time do not land on one port`() {
        client().use { ssh ->
            val barrier = CyclicBarrier(FORWARDS)
            val pool = Executors.newFixedThreadPool(FORWARDS)

            try {
                val ports =
                    pool
                        .invokeAll(
                            (1..FORWARDS).map {
                                Callable {
                                    barrier.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                    ssh.forwardPort(target.localPort) { port ->
                                        barrier.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                        port
                                    }
                                }
                            },
                        ).map { it.get() }

                ports.toSet() shouldHaveSize FORWARDS
            } finally {
                pool.shutdownNow()
            }
        }
    }

    @Test
    fun `the port a forward reports is the one it listens on`() {
        client().use { ssh ->
            ssh.forwardPort(target.localPort, localPort = 0) { port ->
                port shouldNotBe 0
                Socket("127.0.0.1", port).use { it.isConnected shouldBe true }
            }
        }
    }

    companion object {
        private const val FORWARDS = 16

        private const val BARRIER_TIMEOUT_SECONDS = 30L
    }
}
