package de.solidblocks.cloud.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.TimeoutError
import com.microsoft.playwright.options.AriaRole
import com.microsoft.playwright.options.Cookie
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith

/** The frontend dev server, with the backend behind its /api proxy. */
const val APP_URL = "http://localhost:4200"

/** Keycloak, at the address it mints its own urls under (see KC_HOSTNAME in the core stack). */
const val KEYCLOAK_URL = "http://localhost:8081"

/** The backend, addressed directly rather than through the frontend's proxy. */
const val API_URL = "http://localhost:8080"

/** The backend's S3 API, which is mounted under /s3. */
const val S3_API_URL = "$API_URL/s3"

/** Port the local caddy publishes its http listener on (see the core stack). */
const val CADDY_PORT = 8888

/** What keycloak labels the "grant access" answer on the oauth grant page. */
const val GRANT_ACCEPT = "Allow"

/** What keycloak heads the page with once a device sign-in is approved. */
const val DEVICE_APPROVED_HEADER = "blcks-cli is logged in"

/** The root domain the local backend serves its hosts under (see application.yml). */
const val ROOT_DOMAIN = "blcks.local"

/** The environment a registered tenant starts with (see ModelConstants.DEFAULT_ENVIRONMENT_NAME). */
const val DEFAULT_ENVIRONMENT = "default"

/** A headless chromium, optionally with extra command line [args]. */
fun launchChromium(
    playwright: Playwright,
    vararg args: String,
): Browser =
    playwright.chromium().launch(
        BrowserType.LaunchOptions().setHeadless(true).setArgs(args.toList()),
    )

/**
 * The account flows every journey starts with: register, activate, log in. Shared because they are
 * a precondition of the suite; only [RegistrationE2ETest] asserts on them.
 *
 * Each step is screenshotted through [screenshots], so a failure is diagnosable after the browser
 * is gone.
 */
class AppFlows(
    private val screenshots: Screenshots,
    private val mailpit: Mailpit = Mailpit(),
) {
    /**
     * From the home page, register at /registration, then open the Keycloak action link from the
     * email and complete the required actions: set [password] and verify the address.
     */
    fun registerAndActivate(
        page: Page,
        name: String,
        email: String,
        password: String,
    ) {
        page.navigate("$APP_URL/registration")
        page.waitForURL("**/registration")

        page.getByLabel("Name").fill(name)
        page.getByLabel("Email").fill(email)
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Register")).click()
        page.getByText("Registered").waitFor()

        val actionLink = mailpit.awaitActionLink(email)
        page.navigate(actionLink)

        // Execute-actions flow always opens with a confirmation interstitial.
        screenshots.capture(page, "activation-interstitial")
        page.locator("a:has-text(\"Continue\")").click()
        submitNewPassword(page, password, "activation")
    }

    /**
     * From the landing page, clicks "Log in", landing on the Keycloak login page.
     */
    fun openKeycloakLogin(page: Page) {
        page.navigate(APP_URL)
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Log in")).click()
        page.locator("#username").waitFor()
        screenshots.capture(page, "login-form")
    }

    /**
     * Logs in through Keycloak and asserts the sidebar user chip shows the user. The welcome
     * dialog is dismissed before the login, so it does not cover the console the journey drives.
     */
    fun login(
        page: Page,
        username: String,
        password: String,
    ) {
        dismissWelcome(page)
        openKeycloakLogin(page)
        submitCredentials(page, username, password)

        try {
            // Back on the app: the sidebar user chip reflects the signed-in user and
            // exposes the log-out action directly (no dropdown to open).
            val userChip = page.locator(".user-chip")
            userChip.getByText(username).waitFor()
            userChip.textContent() shouldContain username
            page.getByText("Log out").waitFor()
        } catch (e: Throwable) {
            // wherever the login ended up instead is the only evidence left once the
            // browser is gone, so it is captured before the failure propagates
            screenshots.capture(page, "login-failed")
            throw e
        }
        screenshots.capture(page, "logged-in")
    }

    /** Submits [password] for [username] and expects Keycloak to refuse it. */
    fun loginIsRejected(
        page: Page,
        username: String,
        password: String,
    ) {
        openKeycloakLogin(page)
        submitCredentials(page, username, password)

        // the login theme renders the rejection as the field error of the form it
        // re-renders (waiting for it, rather than for the absence of the app, is what
        // makes this fail on an accepted login instead of racing it)
        page.locator("#input-error").waitFor()
        screenshots.capture(page, "login-rejected")
        page.url() shouldStartWith KEYCLOAK_URL
    }

    fun submitCredentials(
        page: Page,
        username: String,
        password: String,
    ) {
        page.locator("#username").fill(username)
        page.locator("#password").fill(password)
        screenshots.capture(page, "login-credentials-entered")
        page.locator("#kc-login, button[type='submit'], input[type='submit']").first().click()
    }

    /**
     * Fills the Keycloak update-password form, submits it, and clicks through the trailing
     * confirmations until none remain or the flow redirects back. [step] names the flow, so the
     * screenshots can be told apart.
     */
    fun submitNewPassword(
        page: Page,
        password: String,
        step: String,
    ) {
        val passwordFields = page.locator("input[type='password']")
        passwordFields.first().waitFor()
        passwordFields.nth(0).fill(password)
        passwordFields.nth(1).fill(password)
        screenshots.capture(page, "$step-password-form")
        page.locator("button[type='submit'], input[type='submit']").first().click()

        repeat(3) {
            try {
                page.locator("a:has-text(\"Continue\")").click(Locator.ClickOptions().setTimeout(4_000.0))
            } catch (ignored: TimeoutError) {
                screenshots.capture(page, "$step-completed")
                return
            }
        }
        screenshots.capture(page, "$step-completed")
    }

    /**
     * Approves a device sign-in in the browser, the half of `blcks-cli auth login` a person does.
     *
     * The CLI prints [verificationUri] and waits. Opening it leads through up to three pages - the
     * code confirmation, the login form and a grant page - and which appear depends on the session
     * and the client. Each is clicked through when it is there, and every step is screenshotted.
     */
    fun approveDeviceLogin(
        page: Page,
        verificationUri: String,
        username: String,
        password: String,
    ) {
        page.navigate(verificationUri)
        screenshots.capture(page, "device-code-opened")

        // the code is already in the url, so this page only wants confirming
        clickIfPresent(page, "#kc-login, button[type='submit'], input[type='submit']")

        if (isPresent(page, "#username")) {
            submitCredentials(page, username, password)
        }

        // Matched by what the control is, not how it is written: the themed page renders a button
        // and keycloakify's fallback an input.
        //
        // The page arrives from the login POST, so it is waited for: a swallowed timeout turned
        // into a device sign-in that was never approved, surfacing a minute later.
        val grant =
            page
                .getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(GRANT_ACCEPT))
                .or(page.locator("#kc-login, input[name='accept'], button[name='accept']"))
                .first()
        try {
            grant.waitFor(Locator.WaitForOptions().setTimeout(15_000.0))
        } catch (e: TimeoutError) {
            screenshots.capture(page, "device-grant-missing")
            throw IllegalStateException("no grant page to approve the device sign-in on, at ${page.url()}", e)
        }

        screenshots.capture(page, "device-grant")
        grant.click()
        page.waitForLoadState()
        screenshots.capture(page, "device-approved")

        // The page the CLI leaves a person on, so it is the one page of the flow nothing else
        // would notice going wrong: the token arrives either way. Keycloak reports the approval
        // through the info page, which the theme renders, and this asks for the heading that
        // renders with.
        try {
            page
                .getByText(DEVICE_APPROVED_HEADER)
                .first()
                .waitFor(Locator.WaitForOptions().setTimeout(15_000.0))
        } catch (e: TimeoutError) {
            throw IllegalStateException(
                "the device sign-in was approved but '$DEVICE_APPROVED_HEADER' was not shown, at ${page.url()}",
                e,
            )
        }
    }

    /**
     * Sets the cookie that "do not show again" sets, see the frontend's `welcome-state.ts`. The
     * dialog opens after every new login and blocks every click behind it. The value is above any
     * `WELCOME_VERSION`, so a new welcome text does not open it here again.
     */
    private fun dismissWelcome(page: Page) {
        page.context().addCookies(
            listOf(Cookie("blcks_welcome_dismissed", Int.MAX_VALUE.toString()).setUrl(APP_URL)),
        )
    }

    /** Whether [selector] is on the page, waiting briefly for a page that is still arriving. */
    private fun isPresent(
        page: Page,
        selector: String,
    ): Boolean =
        try {
            page.locator(selector).first().waitFor(Locator.WaitForOptions().setTimeout(4_000.0))
            true
        } catch (ignored: TimeoutError) {
            false
        }

    /** Clicks the first match of [selector] if there is one, and does nothing if there is not. */
    private fun clickIfPresent(
        page: Page,
        selector: String,
    ) {
        try {
            page.locator(selector).first().click(Locator.ClickOptions().setTimeout(4_000.0))
        } catch (ignored: TimeoutError) {
            // the page this step handles was not part of this flow
        }
    }

    /** Clicks a "Continue" interstitial if one is shown. */
    fun clickProceedIfPresent(
        page: Page,
        step: String,
    ) {
        // captured before the click: whether the link opened the interstitial or the
        // form directly is exactly what this screenshot shows
        screenshots.capture(page, "$step-link-opened")
        try {
            page.locator("a:has-text(\"Continue\")").click(Locator.ClickOptions().setTimeout(4_000.0))
        } catch (ignored: TimeoutError) {
            // No interstitial; the link opened the form directly.
        }
    }
}
