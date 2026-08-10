package de.solidblocks.cloud.admin.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.long
import de.solidblocks.cloud.admin.cli.api.infrastructure.ClientException
import de.solidblocks.cloud.admin.cli.api.infrastructure.ServerException
import de.solidblocks.cloud.admin.cli.api.model.AdminCreateProviderRequest
import de.solidblocks.cloud.admin.cli.api.model.AdminCreateServerTypeRequest
import de.solidblocks.cloud.admin.cli.api.model.AdminRegisterRequest
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Root command. Resolves the API base URL and the admin token (from `BLCKS_TOKEN`) and exposes a
 * [CliContext] to subcommands. The token is resolved lazily so commands that don't call the admin
 * API (e.g. `login`) work without one.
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
    )

    override fun run() {
        currentContext.obj = CliContext(apiUrl, token)
    }
}

class CliContext(
    private val apiUrl: String,
    private val token: String?,
) {
    val api: BlcksApiClient by lazy {
        BlcksApiClient(
            apiUrl,
            token ?: throw CliktError("an admin token is required for this command: pass --token or set BLCKS_TOKEN"),
        )
    }
}

class AdminCommand : CliktCommand(name = "admin", help = "Admin API commands") {
    override fun run() = Unit
}

class AdminWhoamiCommand : CliktCommand(name = "whoami", help = "Show the principal the admin token authenticates as") {
    private val context by requireObject<CliContext>()

    override fun run() {
        val response = callApi { context.api.admin.adminWhoami() }
        echo(response.principal)
    }
}

class TenantCommand : CliktCommand(name = "tenant", help = "Tenant administration commands") {
    override fun run() = Unit
}

class TenantRegisterCommand :
    CliktCommand(name = "register", help = "Register a tenant and its initial user (skips the activation flow)") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Tenant / organization name").required()
    private val email by option("--email", help = "Login email of the initial user").required()
    private val password by option("--password", help = "Password of the initial user").required()

    override fun run() {
        val response = callApi { context.api.admin.adminRegister(AdminRegisterRequest(name = name, email = email, password = password)) }
        echo("registered tenant '${response.name}' (${response.email})")
    }
}

class TenantListCommand : CliktCommand(name = "list", help = "List all tenants") {
    private val context by requireObject<CliContext>()

    override fun run() {
        val response = callApi { context.api.admin.adminListTenants() }
        response.forEach { echo("${it.name}  ${it.resourceId}  ${it.status}  ${it.health}") }
    }
}

class TenantDeleteCommand :
    CliktCommand(
        name = "delete",
        help = "Delete a tenant and all its data, including the Keycloak users and group",
    ) {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Tenant / organization name").required()

    override fun run() {
        callApi { context.api.admin.adminDeleteTenant(name) }
        echo("deleted tenant '$name'")
    }
}

class ProviderCommand : CliktCommand(name = "provider", help = "Provider administration commands") {
    override fun run() = Unit
}

class ProviderCreateCommand : CliktCommand(name = "create", help = "Create a provider") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Provider name").required()
    private val type by option("--type", help = "Provider type").required()

    override fun run() {
        val response = callApi { context.api.admin.adminCreateProvider(AdminCreateProviderRequest(name = name, type = type)) }
        echo("created provider '${response.name}' (${response.type})")
    }
}

class ProviderListCommand : CliktCommand(name = "list", help = "List all providers") {
    private val context by requireObject<CliContext>()

    override fun run() {
        val response = callApi { context.api.admin.adminListProviders() }
        response.forEach { echo("${it.name}  ${it.type}") }
    }
}

class ProviderGetCommand : CliktCommand(name = "get", help = "Show a provider by name") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Provider name").required()

    override fun run() {
        val response = callApi { context.api.admin.adminGetProvider(name) }
        echo("${response.name}  ${response.type}")
    }
}

class ServerTypeCommand : CliktCommand(name = "server-type", help = "Server type administration commands") {
    override fun run() = Unit
}

class ServerTypeCreateCommand : CliktCommand(name = "create", help = "Create a server type") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Server type name").required()
    private val provider by option("--provider", help = "Name of the provider this server type belongs to").required()
    private val cpus by option("--cpus", help = "Number of virtual CPUs").int().required()
    private val memory by option("--memory", help = "Memory in MB").long().required()
    private val diskSize by option("--disk-size", help = "Disk size in GB").long().required()
    private val diskType by option("--disk-type", help = "Disk type (ssd or nvme)").default("ssd")

    override fun run() {
        val response =
            callApi {
                context.api.admin.adminCreateServerType(
                    AdminCreateServerTypeRequest(
                        name = name,
                        provider = provider,
                        cpus = cpus,
                        memory = memory,
                        diskSize = diskSize,
                        diskType = diskType,
                    ),
                )
            }
        echo(
            "created server type '${response.name}' (provider ${response.provider}, " +
                "${response.cpus} cpus, ${response.memory} MB, ${response.diskSize} GB ${response.diskType})",
        )
    }
}

class ServerTypeListCommand : CliktCommand(name = "list", help = "List all server types") {
    private val context by requireObject<CliContext>()

    override fun run() {
        val response = callApi { context.api.admin.adminListServerTypes() }
        response.forEach { echo("${it.name}  ${it.provider}  ${it.cpus}cpu  ${it.memory}MB  ${it.diskSize}GB ${it.diskType}") }
    }
}

class ServerTypeGetCommand : CliktCommand(name = "get", help = "Show a server type by name") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Server type name").required()

    override fun run() {
        val response = callApi { context.api.admin.adminGetServerType(name) }
        echo(
            "${response.name}  ${response.provider}  ${response.cpus}cpu  ${response.memory}MB  ${response.diskSize}GB ${response.diskType}",
        )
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
            LoginCommand(),
            LogoutCommand(),
            AdminCommand().subcommands(AdminWhoamiCommand()),
            TenantCommand().subcommands(TenantRegisterCommand(), TenantListCommand(), TenantDeleteCommand()),
            ProviderCommand().subcommands(ProviderCreateCommand(), ProviderListCommand(), ProviderGetCommand()),
            ServerTypeCommand().subcommands(ServerTypeCreateCommand(), ServerTypeListCommand(), ServerTypeGetCommand()),
        ).main(args)
