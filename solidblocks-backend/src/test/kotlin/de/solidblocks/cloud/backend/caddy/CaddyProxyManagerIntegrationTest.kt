package de.solidblocks.cloud.backend.caddy

import de.solidblocks.caddy.CaddyManager
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.testcontainers.Testcontainers
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.junit.jupiter.Container
import java.io.BufferedReader
import java.net.Socket
import org.testcontainers.junit.jupiter.Testcontainers as TestcontainersExtension

/** Fixed application port, so the configured local address can name it up front. */
private const val APPLICATION_PORT = 18099

/**
 * End to end: on startup [CaddyProxyManager] registers `api.<root-domain>` in a real
 * Caddy, and a request carrying that host name is proxied through to this application.
 *
 * Name resolution is deliberately not exercised — mapping the host name to an address is
 * DNS/infra configuration, not application behavior. The request is sent to Caddy
 * directly with an explicit `Host` header, which is exactly what Caddy's host matcher
 * routes on (a raw socket is used because the JDK http clients block that header).
 */
@TestcontainersExtension
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        CaddyProxyManagerIntegrationTest.CaddyTestConfiguration::class,
    ],
    // a fixed port, so the configured local address matches the running application
    webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
    properties = [
        // replaces the mocked CaddyManager of the shared test configuration
        "spring.main.allow-bean-definition-overriding=true",
        "server.port=$APPLICATION_PORT",
        "solidblocks.root-domain=proxy-test.local",
        // the application runs on the host; testcontainers exposes it to the container
        // under this alias (see exposeHostPorts below)
        "solidblocks.local-address=http://host.testcontainers.internal:$APPLICATION_PORT",
    ],
)
class CaddyProxyManagerIntegrationTest
    @Autowired
    constructor(
        private val caddyManager: CaddyManager,
        private val caddyProxyManager: CaddyProxyManager,
    ) {
        @TestConfiguration
        class CaddyTestConfiguration {
            @Bean
            fun caddyManager(): CaddyManager = CaddyManager("http://${caddy.host}:${caddy.getMappedPort(2019)}")
        }

        @Test
        fun `the api host is registered in caddy on startup`() {
            // the startup hook ran with the context, so the route is already configured
            val servers =
                caddyManager
                    .config()
                    .shouldNotBeNull()
                    .apps
                    .shouldNotBeNull()
                    .http
                    .shouldNotBeNull()
                    .servers

            val route = servers.getValue("blcks").routes.single()
            route.match
                .shouldNotBeNull()
                .single()
                .host shouldBe listOf("api.proxy-test.local")
        }

        @Test
        fun `requests for the api host are proxied to the application`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = caddyProxyManager.apiHost, path = "/api/v1/info")

            response shouldContain "200 OK"
            // proxied by caddy, answered by the application
            response shouldContain "Via: 1.1 Caddy"
            response shouldContain "hello world"
        }

        @Test
        fun `requests for an unknown host are not proxied`() {
            Testcontainers.exposeHostPorts(APPLICATION_PORT)

            val response = get(caddy.host, caddy.getMappedPort(80), host = "somewhere.else.local", path = "/api/v1/info")

            // caddy answers itself instead of proxying: no upstream response body
            response shouldNotContain "Via: 1.1 Caddy"
            response shouldNotContain "hello world"
        }

        /** Minimal HTTP/1.1 GET over a raw socket, so the `Host` header can be set freely. */
        private fun get(
            address: String,
            port: Int,
            host: String,
            path: String,
        ): String =
            Socket(address, port).use { socket ->
                socket.getOutputStream().write(
                    "GET $path HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray(),
                )
                socket.getInputStream().bufferedReader().use(BufferedReader::readText)
            }

        companion object {
            @Container
            @JvmStatic
            val caddy: GenericContainer<*> =
                GenericContainer("caddy:latest")
                    .withCommand(
                        "sh",
                        "-c",
                        """printf "{\n\tadmin 0.0.0.0:2019 {\n\t\torigins localhost 127.0.0.1\n\t}\n}\n" > /etc/caddy/Caddyfile && caddy run --config /etc/caddy/Caddyfile""",
                    ).withExposedPorts(2019, 80)
                    .withAccessToHost(true)
                    .waitingFor(Wait.forHttp("/config/").forPort(2019))
        }
    }
