package de.solidblocks.cloud.admin.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import de.solidblocks.cloud.admin.cli.auth.CredentialsStore
import de.solidblocks.cloud.admin.cli.auth.DeviceFlowException
import de.solidblocks.cloud.admin.cli.auth.KeycloakDeviceFlow
import de.solidblocks.cloud.admin.cli.auth.StoredCredentials
import de.solidblocks.cloud.admin.cli.auth.userDisplayName
import java.io.IOException

class LoginCommand : CliktCommand(name = "login", help = "Log in through the browser using the OAuth device flow") {
    private val keycloakUrl by option(
        "--keycloak-url",
        envvar = "BLCKS_KEYCLOAK_URL",
        help = "Base URL of the Keycloak server",
    ).default("http://localhost:8081")

    private val realm by option("--realm", envvar = "BLCKS_REALM", help = "Keycloak realm").default("blcks")

    private val clientId by option(
        "--client-id",
        envvar = "BLCKS_CLIENT_ID",
        help = "Keycloak client id of the CLI",
    ).default("blcks-cli")

    override fun run() {
        val flow = KeycloakDeviceFlow(keycloakUrl, realm, clientId)
        val authorization = callDeviceFlow { flow.start() }

        echo("Open ${authorization.verificationUriComplete} to approve the login")
        echo("Verification code: ${authorization.userCode}")
        openBrowser(authorization.verificationUriComplete)
        echo("Waiting for approval...")

        val tokens = callDeviceFlow { flow.awaitTokens(authorization) }
        CredentialsStore().save(
            StoredCredentials(
                serverUrl = keycloakUrl,
                realm = realm,
                clientId = clientId,
                accessToken = tokens.accessToken,
                refreshToken = tokens.refreshToken,
            ),
        )

        echo(userDisplayName(tokens.accessToken)?.let { "logged in as $it" } ?: "logged in")
    }
}

class LogoutCommand : CliktCommand(name = "logout", help = "Log out and revoke the stored session") {
    override fun run() {
        val store = CredentialsStore()
        val credentials = store.load()
        if (credentials == null) {
            echo("not logged in")
            return
        }

        credentials.refreshToken?.let { refreshToken ->
            runCatching {
                KeycloakDeviceFlow(credentials.serverUrl, credentials.realm, credentials.clientId).revoke(refreshToken)
            }.onFailure { echo("warning: could not revoke the session: ${it.message}", err = true) }
        }

        store.delete()
        echo("logged out")
    }
}

private fun <T> callDeviceFlow(block: () -> T): T =
    try {
        block()
    } catch (exception: DeviceFlowException) {
        throw CliktError(exception.message ?: "login failed")
    } catch (exception: IOException) {
        throw CliktError("could not reach keycloak: ${exception.message}")
    }

/** Opens [url] in the default browser, best effort - the printed URL is the fallback. */
private fun openBrowser(url: String) {
    val os = System.getProperty("os.name").lowercase()
    val command =
        when {
            os.contains("mac") -> listOf("open", url)
            os.contains("win") -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
            else -> listOf("xdg-open", url)
        }
    runCatching { ProcessBuilder(command).start() }
}
