package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.model.CaddyReverseProxy
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.mock.env.MockEnvironment

class CaddyProxyManagerTest {
    private val manager =
        CaddyProxyManager(
            mock(CaddyManager::class.java),
            SolidblocksBaseConfiguration(rootDomain = "example.com", localAddress = "http://backend.example.internal:9090"),
            MockEnvironment(),
        )

    @Test
    fun `the api host is derived from the root domain`() {
        manager.apiHost shouldBe "api.example.com"
    }

    @Test
    fun `the config proxies the api host to the configured local address`() {
        val server =
            manager
                .apiProxyConfig()
                .apps
                .shouldNotBeNull()
                .http
                .shouldNotBeNull()
                .servers["blcks"]
                .shouldNotBeNull()

        server.listen shouldBe listOf(":80")

        val route = server.routes.single()
        route.match
            .shouldNotBeNull()
            .single()
            .host shouldBe listOf("api.example.com")
        route.terminal shouldBe true

        val proxy = route.handle.single().shouldBeInstanceOf<CaddyReverseProxy>()
        proxy.upstreams.single().dial shouldBe "backend.example.internal:9090"
    }
}
