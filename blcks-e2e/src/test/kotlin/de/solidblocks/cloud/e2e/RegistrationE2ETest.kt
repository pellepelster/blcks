package de.solidblocks.cloud.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.options.AriaRole
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInfo

/**
 * Full registration journey against the running local stack: the frontend on :4200, Keycloak on
 * :8081 and Mailpit on :8025 all have to be up, with a backend behind the /api proxy.
 *
 * Every flow ends in a login: registration and activation are complete only once the new secrets
 * get the user into the app, and a password reset only when the old password stops working.
 *
 * The steps live in [AppFlows], which the other journeys register their accounts with. Every step
 * that touches Keycloak is screenshotted to `build/screenshots/<test>/` (see [Screenshots]).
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

        browser.newContext().use { context ->
            flows.registerAndActivate(context.newPage(), name, email, password)
        }

        // A fresh context has no SSO session, and the login identity is the email, not the display name.
        browser.newContext().use { context ->
            flows.login(context.newPage(), email, password)
        }
    }

    /**
     * The other way in: `blcks-cli auth login`, which signs in with the device authorization grant,
     * because a command line program has no browser to be redirected in.
     *
     * The CLI is not the subject; its own tests cover the flow against a fake provider. This covers
     * whether three things agree: the keycloak client terraform provisions, the grant it offers,
     * and the api's willingness to accept the token. They did not once, and the CLI signed in and
     * was then refused by every endpoint.
     */
    @Test
    fun `sign in from the cli and reach the api with the token`() {
        val suffix = System.currentTimeMillis().toString()
        val name = "e2e-cli-$suffix"
        val email = "e2e-cli-$suffix@blcks.local"
        val password = "Sup3r-Secret-$suffix"

        browser.newContext().use { context ->
            flows.registerAndActivate(context.newPage(), name, email, password)
        }

        val cli = CliLogin()

        // what `blcks-cli auth login` prints and then waits on
        val authorization = cli.authorize()
        authorization.userCode.shouldNotBeBlank()
        authorization.verificationUriComplete shouldContain authorization.userCode

        // the half a person does, in the browser the CLI sent them to
        browser.newContext().use { context ->
            flows.approveDeviceLogin(context.newPage(), authorization.verificationUriComplete, email, password)
        }

        val tokens = cli.awaitTokens(authorization)
        tokens.accessToken.shouldNotBeBlank()

        // the sign-in has to land in an offline session, which takes the client's scope, the
        // user's default role and the realm agreeing; a plain refresh token would end with the
        // console's session
        tokens.refreshTokenType shouldBe "Offline"

        // and the half that broke: the api has to accept a token minted for the CLI's own client
        cli.apiStatus("/api/v1/environments", tokens.accessToken) shouldBe 200
    }

    @Test
    fun `reset password via email and log in with the new password`() {
        val suffix = System.currentTimeMillis().toString()
        val name = "e2e-reset-$suffix"
        val email = "e2e-reset-$suffix@blcks.local"
        val password = "Sup3r-Secret-$suffix"
        val newPassword = "N3w-Secret-$suffix"

        browser.newContext().use { context ->
            flows.registerAndActivate(context.newPage(), name, email, password)
        }

        browser.newContext().use { context ->
            val page = context.newPage()
            flows.openKeycloakLogin(page)

            page.locator("a:has-text(\"Forgot your password\")").click()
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

        browser.newContext().use { context ->
            flows.login(context.newPage(), email, newPassword)
        }

        browser.newContext().use { context ->
            flows.loginIsRejected(context.newPage(), email, password)
        }
    }

    /**
     * The way back in for a registration whose email never arrived. Without it such an account is
     * unreachable and its name and address are taken for good; see issue #137.
     */
    @Test
    fun `ask for the activation email again, and activate with the one that follows`() {
        val suffix = System.currentTimeMillis().toString()
        val name = "e2e-resend-$suffix"
        val email = "e2e-resend-$suffix@blcks.local"
        val password = "Sup3r-Secret-$suffix"

        browser.newContext().use { context ->
            val page = context.newPage()

            page.navigate("$APP_URL/registration")
            page.getByLabel("Name").fill(name)
            page.getByLabel("Email").fill(email)
            page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Register")).click()
            page.getByText("Registered").waitFor()
            mailpit.awaitMessageCount(email, 1)

            screenshots.capture(page, "registered")
            page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Send the email again")).click()
            page.getByText("on its way").waitFor()
            screenshots.capture(page, "activation-email-requested-again")

            // two emails, and the activation still works from the one that came second
            mailpit.awaitMessageCount(email, 2)
            page.navigate(mailpit.awaitActionLink(email))
            flows.clickProceedIfPresent(page, "resent-activation")
            flows.submitNewPassword(page, password, "resent-activation")
        }

        browser.newContext().use { context ->
            flows.login(context.newPage(), email, password)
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
