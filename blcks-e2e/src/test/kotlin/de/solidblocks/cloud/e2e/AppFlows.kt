package de.solidblocks.cloud.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.TimeoutError
import com.microsoft.playwright.options.AriaRole
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith

/** The frontend dev server, with the backend behind its /api proxy. */
const val APP_URL = "http://localhost:4200"

/** Keycloak, at the address it mints its own urls under (see KC_HOSTNAME in the core stack). */
const val KEYCLOAK_URL = "http://localhost:8081"

/** The backend, addressed directly: its S3 API is mounted under /s3. */
const val S3_API_URL = "http://localhost:8080/s3"

/** Port the local caddy publishes its http listener on (see the core stack). */
const val CADDY_PORT = 8888

/** The root domain the local backend serves its hosts under (see application.yml). */
const val ROOT_DOMAIN = "blcks.local"

/** A headless chromium, optionally with extra command line [args]. */
fun launchChromium(
    playwright: Playwright,
    vararg args: String,
): Browser =
    playwright.chromium().launch(
        BrowserType.LaunchOptions().setHeadless(true).setArgs(args.toList()),
    )

/**
 * The account flows every journey starts with: register, activate, log in. They are
 * shared because they are a precondition of the suite rather than the subject of any
 * one test - only [RegistrationE2ETest] asserts on them.
 *
 * Each step is screenshotted through [screenshots], so a failure is diagnosable after
 * the browser is gone.
 */
class AppFlows(
    private val screenshots: Screenshots,
    private val mailpit: Mailpit = Mailpit(),
) {
    /**
     * From the home page, register at /registration, then open the Keycloak
     * action link from the registration email and complete the required actions:
     * set [password] and, through the token itself, verify the email.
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
        page.locator("a:has-text(\"proceed\")").click()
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

    /** Logs in through Keycloak and asserts the sidebar user chip shows the user. */
    fun login(
        page: Page,
        username: String,
        password: String,
    ) {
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
     * Fills the Keycloak update-password form (new password + confirmation),
     * submits it, and clicks through any trailing "proceed" confirmations until
     * none remain or the flow redirects back to the app. [step] names the flow the
     * form belongs to, so its screenshots can be told apart.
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
                page.locator("a:has-text(\"proceed\")").click(Locator.ClickOptions().setTimeout(4_000.0))
            } catch (ignored: TimeoutError) {
                screenshots.capture(page, "$step-completed")
                return
            }
        }
        screenshots.capture(page, "$step-completed")
    }

    /** Clicks a "» Click here to proceed" interstitial if one is shown. */
    fun clickProceedIfPresent(
        page: Page,
        step: String,
    ) {
        // captured before the click: whether the link opened the interstitial or the
        // form directly is exactly what this screenshot shows
        screenshots.capture(page, "$step-link-opened")
        try {
            page.locator("a:has-text(\"proceed\")").click(Locator.ClickOptions().setTimeout(4_000.0))
        } catch (ignored: TimeoutError) {
            // No interstitial; the link opened the form directly.
        }
    }
}
