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

        browser.newContext().use { context ->
            flows.login(context.newPage(), email, password)
        }
    }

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

        val authorization = cli.authorize()
        authorization.userCode.shouldNotBeBlank()
        authorization.verificationUriComplete shouldContain authorization.userCode

        browser.newContext().use { context ->
            flows.approveDeviceLogin(context.newPage(), authorization.verificationUriComplete, email, password)
        }

        val tokens = cli.awaitTokens(authorization)
        tokens.accessToken.shouldNotBeBlank()

        tokens.refreshTokenType shouldBe "Offline"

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

            mailpit.awaitMessageCount(email, 2)
            page.navigate(mailpit.awaitActionLink(email))
            flows.clickProceedIfPresent(page, "resent-activation")
            flows.submitNewPassword(page, password, "resent-activation")
        }

        browser.newContext().use { context ->
            flows.login(context.newPage(), email, password)
        }
    }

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

            page.navigate(activation.replaceAfter("key=", "broken"))
            page.locator("#kc-error-message").waitFor()
            page.getByText(ERROR_TITLE).first().waitFor()
            screenshots.capture(page, "error")

            flows.requestPasswordReset(page, email)

            page.navigate(mailpit.awaitResetPasswordLink(email))
            flows.clickProceedIfPresent(page, "reset")
            page.getByText(UPDATE_PASSWORD_TITLE).first().waitFor()
            flows.submitNewPassword(page, password, "reset")

            page.getByText(VERIFY_EMAIL_TITLE).first().waitFor()
            page.getByText(VERIFY_EMAIL_RESEND).waitFor()
            screenshots.capture(page, "verify-email")

            page.navigate(mailpit.awaitActionLink(email, EmailTexts.ENGLISH.verificationSubject))
            flows.clickProceedIfPresent(page, "verification")

            val authorization = CliLogin().authorize()

            page.navigate(authorization.verificationUri)
            page.locator("#device-user-code").waitFor()
            page.getByText(DEVICE_CODE_TITLE).first().waitFor()
            screenshots.capture(page, "device-user-code-form")
            page.locator("#device-user-code").fill(authorization.userCode)
            page.locator("#kc-login").click()

            if (flows.isPresent(page, "#username")) {
                flows.submitCredentials(page, email, password)
            }

            page.locator("#kc-oauth-grant-form").waitFor()
            screenshots.capture(page, "device-grant")
            page.locator("button[name='accept']").click()

            page.locator("#kc-info-message").waitFor()
            page.getByText(DEVICE_APPROVED_HEADER).first().waitFor()
            screenshots.capture(page, "device-approved")
        }
    }

    @Test
    fun `send every email of the theme and capture it`() {
        val suffix = System.currentTimeMillis().toString()
        val password = "Sup3r-Secret-$suffix"

        browser.newContext().use { context ->
            val page = context.newPage()
            val texts = EmailTexts.ENGLISH
            val name = "e2e-mail-en-$suffix"
            val email = "$name@blcks.local"

            flows.register(page, name, email)
            captureEmail(page, mailpit.awaitMessage(email), texts, "1-welcome")

            page.navigate(mailpit.awaitActionLink(email))
            flows.clickProceedIfPresent(page, "activation")
            flows.submitNewPassword(page, password, "activation")

            val welcomes = mailpit.awaitMessageCount(email, 1)
            flows.register(page, "e2e-twice-$suffix", email)
            mailpit.awaitMessageCount(email, welcomes + 1)
            captureEmail(page, mailpit.awaitMessage(email), texts, "2-account-exists")

            flows.requestPasswordReset(page, email)
            captureEmail(page, mailpit.awaitMessage(email, texts.resetSubject), texts, "3-password-reset")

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
