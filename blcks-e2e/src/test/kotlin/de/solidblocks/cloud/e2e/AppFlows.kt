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

const val APP_URL = "http://localhost:4200"

const val KEYCLOAK_URL = "http://localhost:8081"

const val API_URL = "http://localhost:8080"

const val S3_API_URL = "$API_URL/s3"

const val CADDY_PORT = 8888

const val GRANT_ACCEPT = "Allow"

const val DEVICE_APPROVED_HEADER = "blcks-cli is logged in"

const val ERROR_TITLE = "Something went wrong"
const val UPDATE_PASSWORD_TITLE = "Set your password"
const val VERIFY_EMAIL_TITLE = "Confirm your email address"
const val DEVICE_CODE_TITLE = "Log in to blcks-cli"

const val VERIFY_EMAIL_RESEND = "Send it again"

const val EMAIL_FOOTER_PROVIDER = "Solidblocks, Querkamp 13, 25451 Quickborn"

const val EMAIL_FOOTER_IMPRINT = "$APP_URL/imprint"

const val ROOT_DOMAIN = "blcks.local"

const val DEFAULT_ENVIRONMENT = "default"

data class RegisterLabels(
    val name: String,
    val email: String,
    val submit: String,
    val confirmation: String,
) {
    companion object {
        val ENGLISH = RegisterLabels(name = "Name", email = "Email", submit = "Register", confirmation = "Registered")
        val GERMAN = RegisterLabels(name = "Name", email = "E-Mail", submit = "Registrieren", confirmation = "registriert")
    }
}

data class EmailTexts(
    val welcomeSubject: String,
    val resetSubject: String,
    val verificationSubject: String,
    val footerSupport: String,
) {
    companion object {
        val ENGLISH =
            EmailTexts(
                welcomeSubject = "Your Solidblocks account",
                resetSubject = "Reset your Solidblocks password",
                verificationSubject = "Confirm your email address",
                footerSupport = "If you have a question, write to info@solidblocks.de.",
            )
        val GERMAN =
            EmailTexts(
                welcomeSubject = "Ihr Solidblocks-Konto",
                resetSubject = "Solidblocks-Passwort zurücksetzen",
                verificationSubject = "E-Mail-Adresse bestätigen",
                footerSupport = "Wenn Sie eine Frage haben, schreiben Sie an info@solidblocks.de.",
            )
    }
}

fun launchChromium(
    playwright: Playwright,
    vararg args: String,
): Browser =
    playwright.chromium().launch(
        BrowserType.LaunchOptions().setHeadless(true).setArgs(args.toList()),
    )

class AppFlows(
    private val screenshots: Screenshots,
    private val mailpit: Mailpit = Mailpit(),
) {
    fun registerAndActivate(
        page: Page,
        name: String,
        email: String,
        password: String,
    ) {
        register(page, name, email)

        val actionLink = mailpit.awaitActionLink(email)
        page.navigate(actionLink)

        screenshots.capture(page, "activation-interstitial")
        page.locator("a:has-text(\"Continue\")").click()
        submitNewPassword(page, password, "activation")
    }

    fun register(
        page: Page,
        name: String,
        email: String,
        labels: RegisterLabels = RegisterLabels.ENGLISH,
    ) {
        page.navigate("$APP_URL/registration")
        page.waitForURL("**/registration")

        page.getByLabel(labels.name, Page.GetByLabelOptions().setExact(true)).fill(name)
        page.getByLabel(labels.email).fill(email)
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(labels.submit)).click()

        try {
            page.getByText(labels.confirmation).first().waitFor()
        } catch (e: Throwable) {
            screenshots.capture(page, "registration-failed")
            throw e
        }
    }

    fun switchConsoleLanguage(
        page: Page,
        locale: String,
        labels: RegisterLabels,
    ) {
        page.navigate(APP_URL)
        page.locator("[data-locale='$locale']").click()
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(labels.submit)).first().waitFor()
    }

    fun requestPasswordReset(
        page: Page,
        email: String,
    ) {
        openKeycloakLogin(page)
        page.locator("a:has-text(\"Forgot your password\")").click()
        page.locator("#username").fill(email)
        screenshots.capture(page, "forgot-password-form")
        page.locator("#kc-reset-password, button[type='submit'], input[type='submit']").first().click()
        screenshots.capture(page, "forgot-password-requested")
    }

    fun captureEmail(
        page: Page,
        message: MailpitMessage,
        name: String,
    ) {
        page.navigate(mailpit.htmlUrl(message.id))
        page.waitForLoadState()
        screenshots.capture(page, name)
    }

    fun openKeycloakLogin(page: Page) {
        page.navigate(APP_URL)
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Log in")).click()
        page.locator("#username").waitFor()
        screenshots.capture(page, "login-form")
    }

    fun login(
        page: Page,
        username: String,
        password: String,
    ) {
        dismissWelcome(page)
        openKeycloakLogin(page)
        submitCredentials(page, username, password)

        try {
            val userChip = page.locator(".user-chip")
            userChip.getByText(username).waitFor()
            userChip.textContent() shouldContain username
            page.getByText("Log out").waitFor()
        } catch (e: Throwable) {
            screenshots.capture(page, "login-failed")
            throw e
        }
        screenshots.capture(page, "logged-in")
    }

    fun loginIsRejected(
        page: Page,
        username: String,
        password: String,
    ) {
        openKeycloakLogin(page)
        submitCredentials(page, username, password)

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

    fun approveDeviceLogin(
        page: Page,
        verificationUri: String,
        username: String,
        password: String,
    ) {
        page.navigate(verificationUri)
        screenshots.capture(page, "device-code-opened")

        clickIfPresent(page, "#kc-login, button[type='submit'], input[type='submit']")

        if (isPresent(page, "#username")) {
            submitCredentials(page, username, password)
        }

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

    private fun dismissWelcome(page: Page) {
        page.context().addCookies(
            listOf(Cookie("blcks_welcome_dismissed", Int.MAX_VALUE.toString()).setUrl(APP_URL)),
        )
    }

    fun isPresent(
        page: Page,
        selector: String,
    ): Boolean =
        try {
            page.locator(selector).first().waitFor(Locator.WaitForOptions().setTimeout(4_000.0))
            true
        } catch (ignored: TimeoutError) {
            false
        }

    private fun clickIfPresent(
        page: Page,
        selector: String,
    ) {
        try {
            page.locator(selector).first().click(Locator.ClickOptions().setTimeout(4_000.0))
        } catch (ignored: TimeoutError) {
        }
    }

    fun clickProceedIfPresent(
        page: Page,
        step: String,
    ) {
        screenshots.capture(page, "$step-link-opened")
        try {
            page.locator("a:has-text(\"Continue\")").click(Locator.ClickOptions().setTimeout(4_000.0))
        } catch (ignored: TimeoutError) {
        }
    }
}
