package de.solidblocks.cloud.controller.utils

import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket

class HttpCheckTest {
    @Test
    fun `a port that answers http is healthy`() {
        withHttpServer(200) { port ->
            HttpCheck.checkLocal(port) shouldBe true
        }
    }

    @Test
    fun `a port that answers the last ok status is healthy`() {
        withHttpServer(299) { port ->
            HttpCheck.checkLocal(port) shouldBe true
        }
    }

    @Test
    fun `a port that answers with an error status is unhealthy`() {
        withHttpServer(500) { port ->
            HttpCheck.checkLocal(port) shouldBe false
        }
    }

    @Test
    fun `a port that answers 503 is unhealthy`() {
        withHttpServer(503) { port ->
            HttpCheck.checkLocal(port) shouldBe false
        }
    }

    @Test
    fun `a port that answers 404 is unhealthy`() {
        withHttpServer(404) { port ->
            HttpCheck.checkLocal(port) shouldBe false
        }
    }

    @Test
    fun `a port nothing listens on is unhealthy`() {
        HttpCheck.checkLocal(closedPort()) shouldBe false
    }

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

    @Test
    fun `a port answering a body is healthy`() {
        withHttpServer(200, body = "a".repeat(64 * 1024)) { port ->
            HttpCheck.checkLocal(port) shouldBe true
        }
    }

    @Test
    fun `a port that redirects to a server answering ok is unhealthy`() {
        withHttpServer(200) { elsewhere ->
            withRedirectingServer("http://localhost:$elsewhere/") { port ->
                HttpCheck.checkLocal(port) shouldBe false
            }
        }
    }

    @Test
    fun `a port that redirects to an address nothing serves is unhealthy`() {
        withRedirectingServer("http://localhost:${closedPort()}/") { port ->
            HttpCheck.checkLocal(port) shouldBe false
        }
    }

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

    private fun closedPort() = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
}
