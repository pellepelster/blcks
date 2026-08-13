package de.solidblocks.cloud.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.Playwright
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
 * The steps themselves live in [AppFlows], which the other journeys register their
 * accounts with. Every step that touches Keycloak is screenshotted to
 * `build/screenshots/<test>/` (see [Screenshots]).
 */
@Tag("e2e")
class RegistrationE2ETest {
    private val mailpit = Mailpit()

    private lateinit var screenshots: Screenshots
    private lateinit var flows: AppFlows

    @BeforeEach
    fun prepareScreenshots(testInfo: TestInfo) {
        screenshots = Screenshots.forTest(testInfo.testMethod.get().name)
        flows = AppFlows(screenshots, mailpit)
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
            flows.registerAndActivate(context.newPage(), name, email, password)
        }

        // In a fresh context (no SSO session) the activated account logs in with
        // its new credentials. The login identity is the email, not the display name.
        browser.newContext().use { context ->
            flows.login(context.newPage(), email, password)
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
            flows.registerAndActivate(context.newPage(), name, email, password)
        }

        // Act: from the login page follow "Forgot Password?", request the reset,
        // then open the reset-credentials link from the email and set a new password.
        browser.newContext().use { context ->
            val page = context.newPage()
            flows.openKeycloakLogin(page)

            page.locator("a:has-text(\"Forgot Password\")").click()
            page.locator("#username").fill(email)
            screenshots.capture(page, "forgot-password-form")
            page.locator("#kc-reset-password, button[type='submit'], input[type='submit']").first().click()
            screenshots.capture(page, "forgot-password-requested")

            val resetLink = mailpit.awaitResetPasswordLink(email)
            page.navigate(resetLink)
            // A reset link opened in a fresh context can show a confirmation
            // interstitial before the update-password form.
            flows.clickProceedIfPresent(page, "reset")
            flows.submitNewPassword(page, newPassword, "reset")
        }

        // Assert: the new password gets the user in.
        browser.newContext().use { context ->
            flows.login(context.newPage(), email, newPassword)
        }

        // ... and the password it replaced does not.
        browser.newContext().use { context ->
            flows.loginIsRejected(context.newPage(), email, password)
        }
    }

    companion object {
        private lateinit var playwright: Playwright
        private lateinit var browser: Browser

        @BeforeAll
        @JvmStatic
        fun launch() {
            playwright = Playwright.create()
            browser = launchChromium(playwright)
        }

        @AfterAll
        @JvmStatic
        fun close() {
            if (::browser.isInitialized) browser.close()
            if (::playwright.isInitialized) playwright.close()
        }
    }
}
