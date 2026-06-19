package de.solidblocks.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cli.api.infrastructure.ClientException
import de.solidblocks.cli.api.infrastructure.ServerException
import de.solidblocks.cli.api.model.AdminRegisterRequest
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Root command. Resolves the API base URL and the admin token (from `BLCKS_TOKEN`)
 * and exposes a configured [BlcksApiClient] to subcommands via the Clikt context.
 */
class Blcks : CliktCommand(name = "blcks") {
    private val apiUrl by option(
        "--api-url",
        envvar = "BLCKS_API_URL",
        help = "Base URL of the blcks API",
    ).default("http://localhost:8080")

    private val token by option(
        "--token",
        envvar = "BLCKS_TOKEN",
        help = "Admin API token (defaults to the BLCKS_TOKEN environment variable)",
    ).required()

    override fun run() {
        currentContext.obj = BlcksApiClient(apiUrl, token)
    }
}

class AdminCommand : CliktCommand(name = "admin", help = "Admin API commands") {
    override fun run() = Unit
}

class AdminWhoamiCommand : CliktCommand(name = "whoami", help = "Show the principal the admin token authenticates as") {
    private val api by requireObject<BlcksApiClient>()

    override fun run() {
        val response = callApi { api.admin.adminWhoami() }
        echo(response.principal)
    }
}

class TenantCommand : CliktCommand(name = "tenant", help = "Tenant administration commands") {
    override fun run() = Unit
}

class TenantRegisterCommand :
    CliktCommand(name = "register", help = "Register a tenant and its initial user (skips the activation flow)") {
    private val api by requireObject<BlcksApiClient>()

    private val name by option("--name", help = "Tenant / organization name").required()
    private val email by option("--email", help = "Login email of the initial user").required()
    private val password by option("--password", help = "Password of the initial user").required()

    override fun run() {
        val response = callApi { api.admin.adminRegister(AdminRegisterRequest(name = name, email = email, password = password)) }
        echo("registered tenant '${response.name}' (${response.email})")
    }
}

/**
 * Runs a generated API call, translating transport and HTTP error responses into a
 * [CliktError] so the CLI exits with a clean message instead of a raw stack trace.
 */
fun <T> callApi(block: suspend () -> T): T =
    try {
        runBlocking { block() }
    } catch (exception: ClientException) {
        throw CliktError("request rejected (HTTP ${exception.statusCode}): ${exception.message}")
    } catch (exception: ServerException) {
        throw CliktError("server error (HTTP ${exception.statusCode}): ${exception.message}")
    } catch (exception: IOException) {
        throw CliktError("could not reach the API: ${exception.message}")
    }

fun main(args: Array<String>) =
    Blcks()
        .subcommands(
            AdminCommand().subcommands(AdminWhoamiCommand()),
            TenantCommand().subcommands(TenantRegisterCommand()),
        ).main(args)
