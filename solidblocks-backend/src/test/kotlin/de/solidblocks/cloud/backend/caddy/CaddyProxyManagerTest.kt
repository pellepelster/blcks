package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.model.CaddyFileServer
import de.solidblocks.caddy.model.CaddyReverseProxy
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager.Page
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import io.kotest.matchers.collections.shouldHaveSize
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
            mock(TenantsService::class.java),
            mock(ServicesService::class.java),
            "/srv/pages",
        )

    private fun routes(pages: List<Page>) =
        manager
            .config(pages)
            .apps
            .shouldNotBeNull()
            .http
            .shouldNotBeNull()
            .servers["blcks"]
            .shouldNotBeNull()

    @Test
    fun `the api host is derived from the root domain`() {
        manager.apiHost shouldBe "api.example.com"
    }

    @Test
    fun `a page is served under its name, tenant and root domain from its bucket data directory`() {
        manager.pageHost("acme", "blog") shouldBe "blog.acme.example.com"
        manager.pageRoot("acme", "blog") shouldBe "/srv/pages/acme-blog/data"
    }

    @Test
    fun `the config proxies the api host to the configured local address`() {
        val server = routes(emptyList())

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

    @Test
    fun `the config serves every page from its bucket data directory`() {
        val routes =
            routes(
                listOf(Page("acme", "blog"), Page("acme", "docs"), Page("globex", "www")),
            ).routes

        // the api route plus one per page
        routes shouldHaveSize 4

        val pageRoutes = routes.drop(1)
        pageRoutes.map {
            it.match!!
                .single()
                .host!!
                .single()
        } shouldBe
            listOf("blog.acme.example.com", "docs.acme.example.com", "www.globex.example.com")

        val fileServer =
            pageRoutes
                .first()
                .handle
                .single()
                .shouldBeInstanceOf<CaddyFileServer>()
        fileServer.root shouldBe "/srv/pages/acme-blog/data"
        fileServer.indexNames shouldBe listOf("index.html")
    }
}
