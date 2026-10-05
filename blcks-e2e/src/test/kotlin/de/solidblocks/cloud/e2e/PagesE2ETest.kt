package de.solidblocks.cloud.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.PlaywrightException
import com.microsoft.playwright.options.AriaRole
import com.microsoft.playwright.options.SelectOption
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInfo
import java.util.regex.Pattern

@Tag("e2e")
class PagesE2ETest {
    private lateinit var screenshots: Screenshots
    private lateinit var flows: AppFlows

    @BeforeEach
    fun prepareScreenshots(testInfo: TestInfo) {
        screenshots = Screenshots.forTest(testInfo.testMethod.get().name)
        flows = AppFlows(screenshots)
    }

    @Test
    fun `create a page, connect a domain, publish it with hugo and serve it through caddy`() {
        val suffix = System.currentTimeMillis().toString()
        val tenant = "e2e-pages-$suffix"
        val email = "$tenant@blcks.local"
        val password = "Sup3r-Secret-$suffix"
        val pageName = "site"
        val domain = "e2e-$suffix.$CUSTOM_DOMAIN_ZONE"
        val marker = "blcks e2e $suffix"

        browser.newContext().use { context ->
            flows.registerAndActivate(context.newPage(), tenant, email, password)
        }

        browser.newContext().use { context ->
            val page = context.newPage()
            flows.login(page, email, password)

            createPage(page, pageName)
            createDomain(page, domain)
            AdminApi().verifyDomain(tenant, domain)

            val pageId = openPage(page, pageName)
            connectDomain(page, pageId, domain)

            deployToEnvironment(page, pageId, DEFAULT_ENVIRONMENT)

            val pageHost = "$pageName.$tenant.$ROOT_DOMAIN"
            assertServedAt(page, pageId, listOf("http://$pageHost", "http://$domain"))

            val target = readPublishTarget(page, pageId)
            target.bucket shouldBe "$tenant-$DEFAULT_ENVIRONMENT-$pageName"

            HugoSite(marker).publish(target)

            assertServes(page, pageHost, marker, "page-host")
            assertServes(page, domain, marker, "connected-domain")
        }
    }

    private fun createPage(
        page: Page,
        name: String,
    ) {
        page.navigate("$APP_URL/services/pages")
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName("Create page")).click()
        page.waitForURL("**/services/create**")

        page.getByLabel("Name").fill(name)
        screenshots.capture(page, "page-wizard")
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Create service")).click()

        page.waitForURL("**/services/pages/**")
        screenshots.capture(page, "page-created")
    }

    private fun createDomain(
        page: Page,
        domain: String,
    ) {
        page.navigate("$APP_URL/domains")
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName("Create domain")).click()
        page.waitForURL("**/domains/add")

        page.getByLabel("Domain name", EXACT_LABEL).fill(domain)
        screenshots.capture(page, "domain-form")
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Create domain")).click()

        page.waitForURL(RESOURCE_URL)
        screenshots.capture(page, "domain-created")
    }

    private fun openPage(
        page: Page,
        name: String,
    ): String {
        page.navigate("$APP_URL/services/pages")
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(name).setExact(true)).click()
        page.waitForURL(RESOURCE_URL)

        val id = PAGE_ID.find(page.url())?.groupValues?.get(1)
        id shouldNotBe null
        return id!!
    }

    private fun connectDomain(
        page: Page,
        pageId: String,
        domain: String,
    ) {
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName("Edit")).click()
        page.waitForURL("**/services/pages/$pageId/edit")

        val domains = page.locator("blcks-environment-entity-list-select")
        domains.getByRole(AriaRole.BUTTON, Locator.GetByRoleOptions().setName("+ Add").setExact(true)).click()

        page.locator("#domains-entity-0").selectOption(SelectOption().setLabel(domain))
        page.locator("#domains-environment-0").selectOption(SelectOption().setLabel(DEFAULT_ENVIRONMENT))
        screenshots.capture(page, "domain-selected")

        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Save")).click()
        page.waitForURL("**/services/pages/$pageId/**")
    }

    private fun assertServedAt(
        page: Page,
        pageId: String,
        endpoints: List<String>,
    ) {
        page.navigate("$APP_URL/services/pages/$pageId/endpoints")
        endpoints.forEach {
            page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(it).setExact(true)).waitFor()
        }
        screenshots.capture(page, "endpoints")
    }

    private fun deployToEnvironment(
        page: Page,
        pageId: String,
        environment: String,
    ) {
        page.navigate("$APP_URL/services/pages/$pageId")
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Deploy...")).click()
        page
            .locator(".dropdown-menu")
            .getByRole(AriaRole.BUTTON, Locator.GetByRoleOptions().setName(environment))
            .click()
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(DEPLOY_SUBMIT)).click()

        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName("Go to deployments")).waitFor()
        screenshots.capture(page, "deployed")
    }

    private fun readPublishTarget(
        page: Page,
        pageId: String,
    ): PublishTarget {
        page.navigate("$APP_URL/services/pages/$pageId/publish")

        val snippets = page.locator(".terminal__body pre")
        snippets.first().waitFor()
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Show the secret key")).click()
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Hide the secret key")).waitFor()
        val deploymentTarget = snippets.nth(0).textContent()
        val deployCommand = snippets.nth(1).textContent()
        screenshots.capture(page, "publish-tab")

        val bucketAndEndpoint = BUCKET_AND_ENDPOINT.find(deploymentTarget)
        bucketAndEndpoint shouldNotBe null
        bucketAndEndpoint!!.groupValues[2] shouldBe "http://s3.$ROOT_DOMAIN"

        return PublishTarget(
            bucket = bucketAndEndpoint.groupValues[1],
            endpoint = S3_API_URL,
            accessKey = ACCESS_KEY.find(deployCommand)!!.groupValues[1],
            secretKey = SECRET_KEY.find(deployCommand)!!.groupValues[1],
        )
    }

    private fun assertServes(
        page: Page,
        host: String,
        marker: String,
        step: String,
    ) {
        val url = "http://$host:$CADDY_PORT/"
        val deadline = System.currentTimeMillis() + SERVED_TIMEOUT_MILLIS

        while (!servesMarker(page, url, marker)) {
            if (System.currentTimeMillis() > deadline) {
                screenshots.capture(page, "$step-not-served")
                throw AssertionError("'$url' did not serve '$marker' within ${SERVED_TIMEOUT_MILLIS}ms")
            }
            page.waitForTimeout(POLL_INTERVAL_MILLIS)
        }

        page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setName(marker)).waitFor()
        screenshots.capture(page, "served-via-$step")
    }

    private fun servesMarker(
        page: Page,
        url: String,
        marker: String,
    ) = try {
        page.navigate(url)
        page.content().contains(marker)
    } catch (ignored: PlaywrightException) {
        false
    }

    companion object {
        private val RESOURCE_URL: Pattern = Pattern.compile(".*/[a-z]+/[0-9a-f-]{36}.*")

        private val PAGE_ID = Regex("/services/pages/([0-9a-f-]{36})")

        private const val CUSTOM_DOMAIN_ZONE = "blcks-e2e.test"

        private val EXACT_LABEL: Page.GetByLabelOptions = Page.GetByLabelOptions().setExact(true)

        private val DEPLOY_SUBMIT: Pattern = Pattern.compile("^Deploy version ")

        private val BUCKET_AND_ENDPOINT = Regex("""URL = "s3://([^?]+)\?endpoint=([^&]+)&""")

        private val ACCESS_KEY = Regex("""AWS_ACCESS_KEY_ID=(\S+)""")

        private val SECRET_KEY = Regex("""AWS_SECRET_ACCESS_KEY=(\S+)""")

        private const val SERVED_TIMEOUT_MILLIS = 60_000L

        private const val POLL_INTERVAL_MILLIS = 2_000.0

        private lateinit var playwright: Playwright
        private lateinit var browser: Browser

        @BeforeAll
        @JvmStatic
        fun launch() {
            playwright = Playwright.create()
            browser =
                launchChromium(
                    playwright,
                    "--host-resolver-rules=MAP *.$ROOT_DOMAIN 127.0.0.1, MAP *.$CUSTOM_DOMAIN_ZONE 127.0.0.1",
                )
        }

        @AfterAll
        @JvmStatic
        fun close() {
            if (::browser.isInitialized) browser.close()
            if (::playwright.isInitialized) playwright.close()
        }
    }
}
