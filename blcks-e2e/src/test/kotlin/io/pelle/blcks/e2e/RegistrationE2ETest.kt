package io.pelle.blcks.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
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

        // 1. From the home page, follow the registration button to /registration
        //    and register there.
        browser.newContext().use { context ->
            val page = context.newPage()
            page.navigate(APP_URL)
            page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName("Register")).click()
            page.waitForURL("**/registration")

            page.getByLabel("Name").fill(name)
            page.getByLabel("Email").fill(email)
            page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Register")).click()

            page.getByText("Registered").waitFor()

            // 2. Open the Keycloak action link from the registration email and set
            //    a password (this also verifies the email via the token).
            val actionLink = mailpit.awaitActionLink(email)
            page.navigate(actionLink)
            completePasswordSetup(page, password)
        }

        // 3. In a fresh context (no SSO session) log in with the new credentials.
        browser.newContext().use { context ->
            val page = context.newPage()
            page.navigate(APP_URL)
            page.getByText("Log in with Keycloak").click()

            page.locator("#username").fill(name)
            page.locator("#password").fill(password)
            page.locator("#kc-login, button[type='submit'], input[type='submit']").first().click()

            page.getByText("Signed in as").waitFor()
            page.getByText("Signed in as").textContent() shouldContain name
        }
    }

    /** Fills the Keycloak "Update password" form and submits it. */
    private fun completePasswordSetup(page: Page, password: String) {
        val passwordFields = page.locator("input[type='password']")
        passwordFields.first().waitFor()
        passwordFields.nth(0).fill(password)
        passwordFields.nth(1).fill(password)
        page.locator("button[type='submit'], input[type='submit']").first().click()
        // Wait for the action flow to settle (redirect back to the app or the
        // Keycloak "your account has been updated" confirmation).
        page.waitForLoadState()
    }

    companion object {
        private const val APP_URL = "http://localhost:4200"

        private lateinit var playwright: Playwright
        private lateinit var browser: Browser

        @BeforeAll
        @JvmStatic
        fun launch() {
            playwright = Playwright.create()
            browser = playwright.chromium().launch(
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
