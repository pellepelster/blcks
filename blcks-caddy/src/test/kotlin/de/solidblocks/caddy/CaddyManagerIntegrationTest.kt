package de.solidblocks.caddy

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@Tag("integration")
@Testcontainers
class CaddyManagerIntegrationTest {
    companion object {
        // Bind the admin endpoint to all interfaces and allow port-less localhost origins,
        // so it is reachable through the randomly mapped testcontainers port.
        @Container
        @JvmStatic
        val caddy: GenericContainer<*> =
            GenericContainer("caddy:2.11")
                .withCommand(
                    "sh",
                    "-c",
                    """printf "{\n\tadmin 0.0.0.0:2019 {\n\t\torigins localhost 127.0.0.1\n\t}\n}\n" > /etc/caddy/Caddyfile && caddy run --config /etc/caddy/Caddyfile""",
                ).withExposedPorts(2019, 80)
                .waitingFor(Wait.forHttp("/config/").forPort(2019))
    }

    private fun manager() = CaddyManager("http://${caddy.host}:${caddy.getMappedPort(2019)}")

    @Test
    fun `updateApps replaces the serving config without touching the admin endpoint`() {
        val manager = manager()

        manager.updateApps(
            caddyConfig {
                server("pages") {
                    listen(":80")
                    route { respond(200, "hello from blcks") }
                }
            },
        )

        // the admin endpoint is still reachable - /config/apps did not replace it
        val active = manager.config().shouldNotBeNull()
        active.apps
            ?.http
            ?.servers
            ?.keys shouldBe setOf("pages")

        val response =
            HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://${caddy.host}:${caddy.getMappedPort(80)}/")).GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
        response.statusCode() shouldBe 200
        response.body() shouldBe "hello from blcks"
    }

    @Test
    fun `caddy redirects a request matched by protocol to https`() {
        val manager = manager()

        manager.updateApps(
            caddyConfig {
                server("pages") {
                    listen(":80")
                    // no certificates can be issued for the container, so https is not
                    // served here; what is verified is that caddy accepts the matcher
                    // and answers plain http with the redirect
                    disableAutomaticHttps()
                    route {
                        protocol("http")
                        redirect("https://{http.request.host}{http.request.uri}")
                        terminal()
                    }
                    route { respond(200, "served over http") }
                }
            },
        )

        val response =
            HttpClient
                .newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()
                .send(
                    HttpRequest
                        .newBuilder(URI.create("http://${caddy.host}:${caddy.getMappedPort(80)}/some/path?a=b"))
                        .GET()
                        .build(),
                    HttpResponse.BodyHandlers.ofString(),
                )

        response.statusCode() shouldBe 308
        // {http.request.host} is the host without the port, so the redirect points at
        // standard https - in production that is where the certificate is served
        response.headers().firstValue("Location").orElse(null) shouldBe
            "https://${caddy.host}/some/path?a=b"
    }

    @Test
    fun `an invalid config is rejected with caddy's error message`() {
        val exception =
            shouldThrow<CaddyException> {
                // a listen address without a port is invalid
                manager().updateApps(
                    caddyConfig {
                        server("broken") {
                            listen("not-a-listen-address")
                            route { respond(200) }
                        }
                    },
                )
            }

        // caddy rejects the config at apply time; the exact status differs by failure mode
        exception.status shouldBeGreaterThanOrEqual 400
    }
}
