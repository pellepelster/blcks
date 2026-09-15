package de.solidblocks.cloud.controller.utils

import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * The probe a health check forwards a port to: whether an ok status answers http there. The servers
 * below are real ones on a loopback port the kernel picks, because the http exchange is what is
 * under test: a status that is not 2xx reads as unhealthy, and so does nothing listening.
 */
class HttpCheckTest {
    @Test
    fun `a port that answers http is healthy`() {
        withHttpServer(200) { port ->
            HttpCheck.checkLocal(port) shouldBe true
        }
    }

    /** The upper end of the ok range answers for the whole range. */
    @Test
    fun `a port that answers the last ok status is healthy`() {
        withHttpServer(299) { port ->
            HttpCheck.checkLocal(port) shouldBe true
        }
    }

    /**
     * The probe asks whether the application serves, not only whether its process is there: an
     * application that answers 500 on `/` runs, but it cannot serve.
     */
    @Test
    fun `a port that answers with an error status is unhealthy`() {
        withHttpServer(500) { port ->
            HttpCheck.checkLocal(port) shouldBe false
        }
    }

    /** An application that takes itself out of service says so, and the probe has to believe it. */
    @Test
    fun `a port that answers 503 is unhealthy`() {
        withHttpServer(503) { port ->
            HttpCheck.checkLocal(port) shouldBe false
        }
    }

    /** An application that maps nothing at `/` cannot be told apart from a broken one. */
    @Test
    fun `a port that answers 404 is unhealthy`() {
        withHttpServer(404) { port ->
            HttpCheck.checkLocal(port) shouldBe false
        }
    }

    /** Nothing listening: the connection is refused, which is a failed probe and not a failure. */
    @Test
    fun `a port nothing listens on is unhealthy`() {
        HttpCheck.checkLocal(closedPort()) shouldBe false
    }

    /**
     * A socket that accepts the connection and closes it without a response: a process holding the
     * port but serving no http. The exchange dies rather than timing out.
     */
    @Test
    fun `a port that accepts and answers nothing is unhealthy`() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { socket ->
            val accepting =
                Thread {
                    runCatching { socket.accept().close() }
                }.apply { start() }

            HttpCheck.checkLocal(socket.localPort) shouldBe false

            accepting.join()
        }
    }

    /** The probe reads the status and nothing else, so a body it never asked for cannot hang it. */
    @Test
    fun `a port answering a body is healthy`() {
        withHttpServer(200, body = "a".repeat(64 * 1024)) { port ->
            HttpCheck.checkLocal(port) shouldBe true
        }
    }

    /**
     * The application belongs to the tenant, so the address it names is not one the controller
     * asks. A followed redirect would make the controller fetch that address and read the status
     * of whatever answered there as the health of the application.
     */
    @Test
    fun `a port that redirects to a server answering ok is unhealthy`() {
        withHttpServer(200) { elsewhere ->
            withRedirectingServer("http://localhost:$elsewhere/") { port ->
                HttpCheck.checkLocal(port) shouldBe false
            }
        }
    }

    /** The redirect is the answer, whatever it points at, so a target that does not exist reads the same. */
    @Test
    fun `a port that redirects to an address nothing serves is unhealthy`() {
        withRedirectingServer("http://localhost:${closedPort()}/") { port ->
            HttpCheck.checkLocal(port) shouldBe false
        }
    }

    /**
     * Runs [block] against a loopback http server that answers `/` with [status] and [body], on a
     * port the kernel picks - a fixed one would collide with whatever else runs the tests.
     */
    private fun withHttpServer(
        status: Int,
        body: String = "",
        block: (Int) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

        server.createContext("/") { exchange ->
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            block(server.address.port)
        } finally {
            server.stop(0)
        }
    }

    /**
     * Runs [block] against a loopback http server that answers `/` with a 302 to [location],
     * which is what a tenant application redirecting away looks like to the probe.
     */
    private fun withRedirectingServer(
        location: String,
        block: (Int) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

        server.createContext("/") { exchange ->
            exchange.responseHeaders.add("Location", location)
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.start()

        try {
            block(server.address.port)
        } finally {
            server.stop(0)
        }
    }

    /** A port that was bound and given up again, so nothing listens on it now. */
    private fun closedPort() = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
}
