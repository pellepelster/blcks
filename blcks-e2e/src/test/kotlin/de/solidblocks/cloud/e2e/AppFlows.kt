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

/** Headings the login theme writes, which is what tells a themed page from the keycloak default. */
const val ERROR_TITLE = "Something went wrong"
const val UPDATE_PASSWORD_TITLE = "Set your password"
const val VERIFY_EMAIL_TITLE = "Confirm your email address"
const val DEVICE_CODE_TITLE = "Log in to blcks-cli"

/** The link of the verify-email page that sends the confirmation email again. */
const val VERIFY_EMAIL_RESEND = "Send it again"

/** The provider line of the email footer, the same text in both languages. */
const val EMAIL_FOOTER_PROVIDER = "Solidblocks, Querkamp 13, 25451 Quickborn"

/** Where the imprint link of the email footer points, from BLCKS_CONSOLE_URL on the keycloak container. */
const val EMAIL_FOOTER_IMPRINT = "$APP_URL/imprint"

/** The root domain the local backend serves its hosts under (see application.yml). */
const val ROOT_DOMAIN = "blcks.local"

/** The environment a registered tenant starts with (see ModelConstants.DEFAULT_ENVIRONMENT_NAME). */
const val DEFAULT_ENVIRONMENT = "default"

/**
 * What the registration form of the console is called in one of its two languages. The form is
 * driven by its labels, so a journey that registers in German says so with [GERMAN].
 */
data class RegisterLabels(
    val name: String,
    val email: String,
    val submit: String,
    /** A word of the confirmation the console answers a registration with. */
    val confirmation: String,
) {
    companion object {
        val ENGLISH = RegisterLabels(name = "Name", email = "Email", submit = "Register", confirmation = "Registered")
        val GERMAN = RegisterLabels(name = "Name", email = "E-Mail", submit = "Registrieren", confirmation = "registriert")
    }
}

/**
 * What the emails of the theme are called and end with, in one language of the console
 * (`blcks-keycloak-theme/email-theme/.../messages`).
 */
data class EmailTexts(
    val welcomeSubject: String,
    val resetSubject: String,
    val verificationSubject: String,
    /** The support line of the footer, which every email of the theme ends with. */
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
        register(page, name, email)

        val actionLink = mailpit.awaitActionLink(email)
        page.navigate(actionLink)

        // Execute-actions flow always opens with a confirmation interstitial.
        screenshots.capture(page, "activation-interstitial")
        page.locator("a:has-text(\"Continue\")").click()
        submitNewPassword(page, password, "activation")
    }

    /**
     * Registers [name] under [email] at /registration and leaves it there: the account exists,
     * with the activation email on its way and both required actions still open.
     */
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
            // whatever the form answered instead is the only evidence left once the browser is gone
            screenshots.capture(page, "registration-failed")
            throw e
        }
    }

    /**
     * Switches the console to [locale] with the flag of the landing page, and waits until the page
     * is in that language ([labels] names it). The console sends its language as `Accept-Language`,
     * which is what the registration stores on the user and keycloak writes its emails in.
     */
    fun switchConsoleLanguage(
        page: Page,
        locale: String,
        labels: RegisterLabels,
    ) {
        page.navigate(APP_URL)
        page.locator("[data-locale='$locale']").click()
        // the card that leads to the registration is a link, and its text is the word the form
        // submits with, thus it says which language the page is in now
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(labels.submit)).first().waitFor()
    }

    /**
     * Asks for a password reset from the login page: "Forgot your password", then [email]. Leaves
     * the browser on the page keycloak answers with, and each step is screenshotted.
     */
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

    /**
     * Screenshots [message] as a reader gets it: [page] is sent to the html part Mailpit renders
     * on its own, with none of its web ui around it.
     */
    fun captureEmail(
        page: Page,
        message: MailpitMessage,
        name: String,
    ) {
        page.navigate(mailpit.htmlUrl(message.id))
        page.waitForLoadState()
        screenshots.capture(page, name)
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
