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

/**
 * The local end of a forward, which the controller opens once per health check. Several of them
 * are opened at the same moment - every deployment of a tenant is checked on its own job - so the
 * local port each one lands on has to be its own.
 */
class SSHClientPortForwardTest {
    // rsa on both ends: the client restricts the host key algorithms to the kind of key it
    // carries, and an in-process server signs an rsa host key without a security provider of its own
    private val keyPair = SSHKeyUtils.RSA.generate()

    private lateinit var sshd: SshServer

    /** What the forwards point at: a listener that accepts and drops, which is enough to bind. */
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

    /**
     * Forwards opened at the same moment each get a port of their own.
     *
     * A local port that is looked up before it is bound is only free until the probe socket is
     * closed, so two forwards set up together were handed the same number and the second failed
     * with `Address already in use`. The kernel picks the port as part of the bind now.
     */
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
                                    // held open until every one of them is, so no port is
                                    // given up while another forward is still being bound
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

    /**
     * The port handed to the caller is read off the forward, not the number that was asked for.
     *
     * Asking for 0 is what makes the two tell apart: the kernel binds a port of its own, and a
     * caller handed the 0 back could reach nothing.
     */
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
        /** Enough at once that two of them picking the same free port is more likely than not. */
        private const val FORWARDS = 16

        private const val BARRIER_TIMEOUT_SECONDS = 30L
    }
}
