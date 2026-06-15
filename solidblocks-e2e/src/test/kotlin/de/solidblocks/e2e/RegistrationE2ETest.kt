package de.solidblocks.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.TimeoutError
import com.microsoft.playwright.options.AriaRole
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/**
 * Full registration journey against the running local stack. Assumes the env is
 * up via `mise env:local:start` and the apps via `mise dev run` (frontend on
 * :4200, Keycloak on :8081, Mailpit on :8025).
 *
 * Run with `mise e2e`.
 */
class RegistrationE2ETest {
    private val mailpit = Mailpit()

    @Test
    fun `register, complete via email and log in`() {
        val suffix = System.currentTimeMillis().toString()
        val name = "e2e-user-$suffix"
        val email = "e2e-$suffix@blcks.local"
        val password = "Sup3r-Secret-$suffix"

        // Register and set a password via the registration email.
        browser.newContext().use { context ->
            registerAndSetPassword(context.newPage(), name, email, password)
        }

        // In a fresh context (no SSO session) log in with the new credentials.
        // The login identity is the email, not the display name.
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

        // Arrange: a registered user with a known password.
        browser.newContext().use { context ->
            registerAndSetPassword(context.newPage(), name, email, password)
        }

        // Act: from the login page follow "Forgot Password?", request the reset,
        // then open the reset-credentials link from the email and set a new password.
        browser.newContext().use { context ->
            val page = context.newPage()
            openKeycloakLogin(page)

            page.locator("a:has-text(\"Forgot Password\")").click()
            page.locator("#username").fill(email)
            page.locator("#kc-reset-password, button[type='submit'], input[type='submit']").first().click()

            val resetLink = mailpit.awaitResetPasswordLink(email)
            page.navigate(resetLink)
            // A reset link opened in a fresh context can show a confirmation
            // interstitial before the update-password form.
            clickProceedIfPresent(page)
            submitNewPassword(page, newPassword)
        }

        // Assert: the new password works (and, implicitly, the old one is gone).
        browser.newContext().use { context ->
            login(context.newPage(), email, newPassword)
        }
    }

    /**
     * From the home page, register at /registration, then open the Keycloak
     * action link from the registration email and set [password] (which also
     * verifies the email via the token).
     */
    private fun registerAndSetPassword(
        page: Page,
        name: String,
        email: String,
        password: String,
    ) {
        page.navigate(APP_URL)
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName("Register")).click()
        page.waitForURL("**/registration")

        page.getByLabel("Name").fill(name)
        page.getByLabel("Email").fill(email)
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Register")).click()
        page.getByText("Registered").waitFor()

        val actionLink = mailpit.awaitActionLink(email)
        page.navigate(actionLink)

        // Execute-actions flow always opens with a confirmation interstitial.
        page.locator("a:has-text(\"proceed\")").click()
        submitNewPassword(page, password)
    }

    /**
     * From the app, opens the nav personal menu and clicks "Log in", landing on
     * the Keycloak login page.
     */
    private fun openKeycloakLogin(page: Page) {
        page.navigate(APP_URL)
        page.locator(".dropdown-toggle").click()
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Log in")).click()
    }

    /** Logs in through Keycloak and asserts the nav personal menu shows the user. */
    private fun login(
        page: Page,
        username: String,
        password: String,
    ) {
        openKeycloakLogin(page)

        page.locator("#username").fill(username)
        page.locator("#password").fill(password)
        page.locator("#kc-login, button[type='submit'], input[type='submit']").first().click()

        // Back on the app: the personal menu reflects the signed-in user.
        val personalMenu = page.locator(".dropdown-toggle")
        personalMenu.getByText(username).waitFor()
        personalMenu.textContent() shouldContain username
        personalMenu.click()
        page.getByText("Log out").waitFor()
    }

    /**
     * Fills the Keycloak update-password form (new password + confirmation),
     * submits it, and clicks through any trailing "proceed" confirmations until
     * none remain or the flow redirects back to the app.
     */
    private fun submitNewPassword(
        page: Page,
        password: String,
    ) {
        val passwordFields = page.locator("input[type='password']")
        passwordFields.first().waitFor()
        passwordFields.nth(0).fill(password)
        passwordFields.nth(1).fill(password)
        page.locator("button[type='submit'], input[type='submit']").first().click()

        repeat(3) {
            try {
                page.locator("a:has-text(\"proceed\")").click(Locator.ClickOptions().setTimeout(4_000.0))
            } catch (ignored: TimeoutError) {
                return
            }
        }
    }

    /** Clicks a "» Click here to proceed" interstitial if one is shown. */
    private fun clickProceedIfPresent(page: Page) {
        try {
            page.locator("a:has-text(\"proceed\")").click(Locator.ClickOptions().setTimeout(4_000.0))
        } catch (ignored: TimeoutError) {
            // No interstitial; the link opened the form directly.
        }
    }

    companion object {
        private const val APP_URL = "http://localhost:4200"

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
