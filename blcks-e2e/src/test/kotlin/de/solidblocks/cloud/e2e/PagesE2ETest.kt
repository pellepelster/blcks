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

/**
 * The publishing journey against the running local stack: a registered tenant creates a page, adds
 * a domain, connects the two, publishes the example hugo site through the S3 endpoint and finds it
 * served by caddy, under the page's own host name and under the domain.
 *
 * Beyond the stack [RegistrationE2ETest] needs, this drives the backend's S3 API on :8080 and the
 * caddy container on :8888, which serves the pages from the directory the S3 backend writes to. So
 * the backend has to run from the `blcks-controller` directory, whose relative `s3.data-dir` caddy
 * bind-mounts.
 *
 * `*.blcks.local` and `*.blcks-e2e.test` resolve nowhere, so the browser gets resolver rules
 * mapping them onto the loopback address caddy is published on (see [launch]).
 */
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
        // registration names the tenant after the user, and the tenant name is part of
        // both the bucket and the page's host name
        val tenant = "e2e-pages-$suffix"
        val email = "$tenant@blcks.local"
        val password = "Sup3r-Secret-$suffix"
        val pageName = "site"
        // domain names are unique across all tenants, and this one has to be covered by
        // a resolver rule to be reachable; the platform refuses custom domains below its
        // root domain
        val domain = "e2e-$suffix.$CUSTOM_DOMAIN_ZONE"
        // carried by the deployed site, so what caddy serves is provably this run's upload
        val marker = "blcks e2e $suffix"

        browser.newContext().use { context ->
            flows.registerAndActivate(context.newPage(), tenant, email, password)
        }

        browser.newContext().use { context ->
            val page = context.newPage()
            flows.login(page, email, password)

            createPage(page, pageName)
            createDomain(page, domain)
            // only a verified domain can be connected, and a journey cannot set the TXT record
            AdminApi().verifyDomain(tenant, domain)

            val pageId = openPage(page, pageName)
            connectDomain(page, pageId, domain)

            // the bucket and the keys that may write to it belong to the service and the
            // environment together, so they exist only once the page is deployed there
            deployToEnvironment(page, pageId, DEFAULT_ENVIRONMENT)

            // the endpoints tab lists the addresses of the environments the page is deployed in
            val pageHost = "$pageName.$tenant.$ROOT_DOMAIN"
            assertServedAt(page, pageId, listOf("http://$pageHost", "http://$domain"))

            val target = readPublishTarget(page, pageId)
            target.bucket shouldBe "$tenant-$DEFAULT_ENVIRONMENT-$pageName"

            HugoSite(marker).publish(target)

            // both hosts are answered by the same file server, configured by the caddy
            // reconciliation the page create and the domain connect triggered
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

        // the wizard opens the service it created once it exists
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

        // exact: the field's help toggle is labelled "Explain Domain name"
        page.getByLabel("Domain name", EXACT_LABEL).fill(domain)
        screenshots.capture(page, "domain-form")
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Create domain")).click()

        // the created domain's own view is where a successful add lands
        page.waitForURL(RESOURCE_URL)
        screenshots.capture(page, "domain-created")
    }

    /** Opens the page from the list and returns its id, which its tabs are addressed by. */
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

    /**
     * Connects [domain] to the page in the editor. The selection is the page's, not the domain's,
     * because a domain serves at most one service.
     *
     * The page's domains are an `environmententitylist` option, one row per domain and
     * environment, so a row is added and both halves are picked by name.
     */
    private fun connectDomain(
        page: Page,
        pageId: String,
        domain: String,
    ) {
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName("Edit")).click()
        page.waitForURL("**/services/pages/$pageId/edit")

        val domains = page.locator("blcks-environment-entity-list-select")
        domains.getByRole(AriaRole.BUTTON, Locator.GetByRoleOptions().setName("+ Add").setExact(true)).click()

        // the two selects of the row it added, named after the option's attribute
        page.locator("#domains-entity-0").selectOption(SelectOption().setLabel(domain))
        page.locator("#domains-environment-0").selectOption(SelectOption().setLabel(DEFAULT_ENVIRONMENT))
        screenshots.capture(page, "domain-selected")

        // saving returns to the service that was edited rather than to the overview, and the
        // service view opens on a tab of its own
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Save")).click()
        page.waitForURL("**/services/pages/$pageId/**")
    }

    /** Asserts the page's endpoints tab lists exactly the addresses it is served under. */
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

    /**
     * Deploys the page into [environment] from the service view's deploy menu. A pages service
     * brings no machine of its own, so the dialog only states the plan and is submitted as it is.
     */
    private fun deployToEnvironment(
        page: Page,
        pageId: String,
        environment: String,
    ) {
        page.navigate("$APP_URL/services/pages/$pageId")
        // the action's label ends in an ellipsis, since choosing the environment comes next
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Deploy...")).click()
        // the menu entry names the environment and, beside it, what the deployment would do -
        // so it is matched on the name it carries rather than on the whole label
        page
            .locator(".dropdown-menu")
            .getByRole(AriaRole.BUTTON, Locator.GetByRoleOptions().setName(environment))
            .click()
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(DEPLOY_SUBMIT)).click()

        // the dialog offers the deployment list once the deployment was accepted
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName("Go to deployments")).waitFor()
        screenshots.capture(page, "deployed")
    }

    /**
     * Reads the bucket and the S3 secrets off the publish tab, where a user copies them from.
     *
     * The endpoint is the exception: `s3.<root-domain>` has no local DNS, and a signature is bound
     * to the host the request goes to, so the upload is signed for the backend's own address.
     */
    private fun readPublishTarget(
        page: Page,
        pageId: String,
    ): PublishTarget {
        page.navigate("$APP_URL/services/pages/$pageId/publish")

        val snippets = page.locator(".terminal__body pre")
        snippets.first().waitFor()
        // the secret key is masked in the command until the reader shows it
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

    /**
     * Waits for caddy to serve the deployed site under [host]. Retried, because a push that could
     * not be delivered is only healed by the periodic reconcile.
     */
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
        // caddy answers a host it has no route for before the configuration arrives,
        // and drops the connection while it reloads
        false
    }

    companion object {
        /** `/<kind>/<uuid>`, the address of a single resource in the console. */
        private val RESOURCE_URL: Pattern = Pattern.compile(".*/[a-z]+/[0-9a-f-]{36}.*")

        private val PAGE_ID = Regex("/services/pages/([0-9a-f-]{36})")

        /** Where the journey registers its custom domain: `.test` is reserved (RFC 2606) and outside the root domain. */
        private const val CUSTOM_DOMAIN_ZONE = "blcks-e2e.test"

        /** A field by its whole label: a substring would also match the label of the field's help toggle. */
        private val EXACT_LABEL: Page.GetByLabelOptions = Page.GetByLabelOptions().setExact(true)

        /** The deploy dialog's submit button, whose label carries the version it deploys. */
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
            // the served hosts have no dns; caddy answers them on the loopback address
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
