package de.solidblocks.cloud.backend.caddy

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.caddy.model.CaddyFileServer
import de.solidblocks.caddy.model.CaddyReverseProxy
import de.solidblocks.caddy.model.CaddyRewrite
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

        val route = server.routes.first()
        route.match
            .shouldNotBeNull()
            .single()
            .host shouldBe listOf("api.example.com")
        route.terminal shouldBe true

        val proxy = route.handle.single().shouldBeInstanceOf<CaddyReverseProxy>()
        proxy.upstreams.single().dial shouldBe "backend.example.internal:9090"
    }

    @Test
    fun `the config proxies the s3 host to the applications s3 api`() {
        val route = routes(emptyList()).routes[1]

        route.match
            .shouldNotBeNull()
            .single()
            .host shouldBe listOf("s3.example.com")
        route.terminal shouldBe true

        // clients address buckets at the root of the s3 host; the path is prefixed on the way in
        val rewrite = route.handle.first().shouldBeInstanceOf<CaddyRewrite>()
        rewrite.uri shouldBe "/s3{http.request.uri}"

        val proxy = route.handle.last().shouldBeInstanceOf<CaddyReverseProxy>()
        proxy.upstreams.single().dial shouldBe "backend.example.internal:9090"
    }

    @Test
    fun `the s3 endpoint is the s3 host`() {
        manager.s3Host shouldBe "s3.example.com"
        manager.s3Endpoint shouldBe "http://s3.example.com"
    }

    @Test
    fun `the config serves every page from its bucket data directory`() {
        val routes =
            routes(
                listOf(Page("acme", "blog"), Page("acme", "docs"), Page("globex", "www")),
            ).routes

        // the api and s3 routes plus one per page
        routes shouldHaveSize 5

        val pageRoutes = routes.drop(2)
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
