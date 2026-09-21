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
 * An account flow ends in a login: registration and activation are complete only once the new
 * secrets get the user into the app, and a password reset only when the old password stops working.
 * The last two journeys cover the look instead: each page the theme overrides, and each email it
 * sends.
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
            flows.requestPasswordReset(page, email)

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

    /**
     * Every page the theme overrides (`blcks-keycloak-theme/src/login/KcPage.ts`), in one journey,
     * each screenshotted and each recognized by a text of the theme. Nothing else says what a
     * person meets on these pages: the other journeys drive them through css selectors alone.
     *
     * The account is registered and never activated, which is what keeps VERIFY_EMAIL open through
     * the password reset and brings up the verify-email page after it.
     */
    @Test
    fun `visit every themed keycloak page and capture it`() {
        val suffix = System.currentTimeMillis().toString()
        val name = "e2e-pages-$suffix"
        val email = "e2e-pages-$suffix@blcks.local"
        val password = "Sup3r-Secret-$suffix"

        browser.newContext().use { context ->
            val page = context.newPage()

            flows.register(page, name, email)
            val activation = mailpit.awaitActionLink(email)

            // error.ftl: the same link with a key that no longer parses, which is how an edited
            // or long expired activation link reaches a person
            page.navigate(activation.replaceAfter("key=", "broken"))
            page.locator("#kc-error-message").waitFor()
            page.getByText(ERROR_TITLE).first().waitFor()
            screenshots.capture(page, "error")

            // login.ftl and login-reset-password.ftl, both captured by the flow
            flows.requestPasswordReset(page, email)

            // login-update-password.ftl, from the link of the reset email
            page.navigate(mailpit.awaitResetPasswordLink(email))
            flows.clickProceedIfPresent(page, "reset")
            page.getByText(UPDATE_PASSWORD_TITLE).first().waitFor()
            flows.submitNewPassword(page, password, "reset")

            // login-verify-email.ftl: the reset satisfies UPDATE_PASSWORD and leaves VERIFY_EMAIL.
            // Reaching the page is what sends the confirmation email; the link only asks again,
            // which keycloak refuses inside its cooldown, thus it is read and not clicked.
            page.getByText(VERIFY_EMAIL_TITLE).first().waitFor()
            page.getByText(VERIFY_EMAIL_RESEND).waitFor()
            screenshots.capture(page, "verify-email")

            // Confirm the address from the email that page sent. Without it the account still has
            // VERIFY_EMAIL open, and the device sign-in below would meet the verify-email page
            // again in place of the grant.
            page.navigate(mailpit.awaitActionLink(email, EmailTexts.ENGLISH.verificationSubject))
            flows.clickProceedIfPresent(page, "verification")

            // the two pages of a device sign-in, from an authorization the CLI would have started
            val authorization = CliLogin().authorize()

            // login-oauth2-device-verify-user-code.ftl: the address without the code in it, which
            // is where a person types the code the CLI printed
            page.navigate(authorization.verificationUri)
            page.locator("#device-user-code").waitFor()
            page.getByText(DEVICE_CODE_TITLE).first().waitFor()
            screenshots.capture(page, "device-user-code-form")
            page.locator("#device-user-code").fill(authorization.userCode)
            page.locator("#kc-login").click()

            // whether the login comes in between depends on the session this context has by now
            if (flows.isPresent(page, "#username")) {
                flows.submitCredentials(page, email, password)
            }

            // login-oauth-grant.ftl
            page.locator("#kc-oauth-grant-form").waitFor()
            screenshots.capture(page, "device-grant")
            page.locator("button[name='accept']").click()

            // info.ftl, as the page the CLI leaves a person on
            page.locator("#kc-info-message").waitFor()
            page.getByText(DEVICE_APPROVED_HEADER).first().waitFor()
            screenshots.capture(page, "device-approved")
        }
    }

    /**
     * Each email the theme sends (`blcks-keycloak-theme/email-theme`): triggered through the flow
     * that sends it, asserted to carry the footer, and screenshotted as a reader gets it.
     *
     * The footer is the part no other journey would notice the loss of, and the German welcome
     * email is what covers `messages_de.properties`: the language of the console reaches keycloak
     * as the `locale` of the user, and the emails follow it. The other three German emails are
     * left out here, because their flows go through login pages this suite drives in English.
     */
    @Test
    fun `send every email of the theme and capture it`() {
        val suffix = System.currentTimeMillis().toString()
        val password = "Sup3r-Secret-$suffix"

        browser.newContext().use { context ->
            val page = context.newPage()
            val texts = EmailTexts.ENGLISH
            val name = "e2e-mail-en-$suffix"
            val email = "$name@blcks.local"

            // 1. the welcome email of a registration
            flows.register(page, name, email)
            captureEmail(page, mailpit.awaitMessage(email), texts, "1-welcome")

            // activate it, so that the next registration meets an account that is in use
            page.navigate(mailpit.awaitActionLink(email))
            flows.clickProceedIfPresent(page, "activation")
            flows.submitNewPassword(page, password, "activation")

            // 2. what an address that has an account gets in place of a second welcome. The name
            // has to be an unrelated one: a name that is taken, or close to a taken one, is
            // refused before the address is looked at.
            val welcomes = mailpit.awaitMessageCount(email, 1)
            flows.register(page, "e2e-twice-$suffix", email)
            mailpit.awaitMessageCount(email, welcomes + 1)
            captureEmail(page, mailpit.awaitMessage(email), texts, "2-account-exists")

            // 3. the password reset
            flows.requestPasswordReset(page, email)
            captureEmail(page, mailpit.awaitMessage(email, texts.resetSubject), texts, "3-password-reset")

            // 4. the confirmation of an address. It takes a second account: keycloak sends this
            // one from the verify-email page, which only an account with VERIFY_EMAIL still open
            // reaches - and the reset above has just closed that of the first one.
            val pendingName = "e2e-mail-pending-$suffix"
            val pending = "$pendingName@blcks.local"
            flows.register(page, pendingName, pending)
            flows.requestPasswordReset(page, pending)
            page.navigate(mailpit.awaitResetPasswordLink(pending))
            flows.clickProceedIfPresent(page, "pending")
            flows.submitNewPassword(page, password, "pending")
            page.getByText(VERIFY_EMAIL_TITLE).first().waitFor()
            captureEmail(page, mailpit.awaitMessage(pending, texts.verificationSubject), texts, "4-email-verification")
        }

        // the same welcome email, from a console in German
        browser.newContext().use { context ->
            val page = context.newPage()
            val name = "e2e-mail-de-$suffix"
            val email = "$name@blcks.local"

            flows.switchConsoleLanguage(page, "de", RegisterLabels.GERMAN)
            flows.register(page, name, email, RegisterLabels.GERMAN)

            val welcome = mailpit.awaitMessage(email)
            welcome.subject shouldBe EmailTexts.GERMAN.welcomeSubject
            captureEmail(page, welcome, EmailTexts.GERMAN, "5-welcome-german")
        }
    }

    /** Asserts that [message] carries the three lines of the footer, then screenshots it. */
    private fun captureEmail(
        page: Page,
        message: MailpitMessage,
        texts: EmailTexts,
        name: String,
    ) {
        message.text shouldContain texts.footerSupport
        message.text shouldContain EMAIL_FOOTER_PROVIDER
        message.text shouldContain EMAIL_FOOTER_IMPRINT
        flows.captureEmail(page, message, name)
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
