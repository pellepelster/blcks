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
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInfo

/**
 * Full registration journey against the running local stack: the frontend on :4200,
 * Keycloak on :8081 and Mailpit on :8025 all have to be up, with a backend behind
 * the frontend's /api proxy.
 *
 * Every flow ends in a login, because that is what the flow is for: registration
 * and activation are only complete once the new credentials get the user into the
 * app, and a password reset only counts when the new password works and the old
 * one does not.
 *
 * Every step that touches Keycloak is screenshotted to `build/screenshots/<test>/`
 * (see [Screenshots]).
 */
@Tag("e2e")
class RegistrationE2ETest {
    private val mailpit = Mailpit()

    private lateinit var screenshots: Screenshots

    @BeforeEach
    fun prepareScreenshots(testInfo: TestInfo) {
        screenshots = Screenshots.forTest(testInfo.testMethod.get().name)
    }

    @Test
    fun `register, activate via email and log in`() {
        val suffix = System.currentTimeMillis().toString()
        val name = "e2e-user-$suffix"
        val email = "e2e-$suffix@blcks.local"
        val password = "Sup3r-Secret-$suffix"

        // Register and activate the account (set a password, verify the email)
        // through the link from the registration email.
        browser.newContext().use { context ->
            registerAndActivate(context.newPage(), name, email, password)
        }

        // In a fresh context (no SSO session) the activated account logs in with
        // its new credentials. The login identity is the email, not the display name.
        browser.newContext().use { context ->
            login(context.newPage(), email, password)
        }
    }

    @Test
    fun `reset password via email and log in with the new password`() {
        val suffix = System.currentTimeMillis().toString()
        val name = "e2e-reset-$suffix"
        val email = "e2e-reset-$suffix@blcks.local"
        val password = "Sup3r-Secret-$suffix"
        val newPassword = "N3w-Secret-$suffix"

        // Arrange: a registered, activated user with a known password.
        browser.newContext().use { context ->
            registerAndActivate(context.newPage(), name, email, password)
        }

        // Act: from the login page follow "Forgot Password?", request the reset,
        // then open the reset-credentials link from the email and set a new password.
        browser.newContext().use { context ->
            val page = context.newPage()
            openKeycloakLogin(page)

            page.locator("a:has-text(\"Forgot Password\")").click()
            page.locator("#username").fill(email)
            screenshots.capture(page, "forgot-password-form")
            page.locator("#kc-reset-password, button[type='submit'], input[type='submit']").first().click()
            screenshots.capture(page, "forgot-password-requested")

            val resetLink = mailpit.awaitResetPasswordLink(email)
            page.navigate(resetLink)
            // A reset link opened in a fresh context can show a confirmation
            // interstitial before the update-password form.
            clickProceedIfPresent(page, "reset")
            submitNewPassword(page, newPassword, "reset")
        }

        // Assert: the new password gets the user in.
        browser.newContext().use { context ->
            login(context.newPage(), email, newPassword)
        }

        // ... and the password it replaced does not.
        browser.newContext().use { context ->
            loginIsRejected(context.newPage(), email, password)
        }
    }

    /**
     * From the home page, register at /registration, then open the Keycloak
     * action link from the registration email and complete the required actions:
     * set [password] and, through the token itself, verify the email.
     */
    private fun registerAndActivate(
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
    private fun openKeycloakLogin(page: Page) {
        page.navigate(APP_URL)
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Log in")).click()
        page.locator("#username").waitFor()
        screenshots.capture(page, "login-form")
    }

    /** Logs in through Keycloak and asserts the sidebar user chip shows the user. */
    private fun login(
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
    private fun loginIsRejected(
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

    private fun submitCredentials(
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
    private fun submitNewPassword(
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
    private fun clickProceedIfPresent(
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

    companion object {
        private const val APP_URL = "http://localhost:4200"

        private const val KEYCLOAK_URL = "http://localhost:8081"

        private lateinit var playwright: Playwright
        private lateinit var browser: Browser

        @BeforeAll
        @JvmStatic
        fun launch() {
            playwright = Playwright.create()
            browser =
                playwright.chromium().launch(
                    BrowserType.LaunchOptions().setHeadless(true),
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
