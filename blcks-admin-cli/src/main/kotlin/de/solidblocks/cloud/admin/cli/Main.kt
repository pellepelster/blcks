package de.solidblocks.cloud.admin.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import de.solidblocks.cloud.admin.cli.admin.AdminCommand
import de.solidblocks.cloud.admin.cli.admin.AdminWhoamiCommand
import de.solidblocks.cloud.admin.cli.api.infrastructure.ClientException
import de.solidblocks.cloud.admin.cli.api.infrastructure.ServerException
import de.solidblocks.cloud.admin.cli.domain.DomainCommand
import de.solidblocks.cloud.admin.cli.domain.DomainVerifyCommand
import de.solidblocks.cloud.admin.cli.provider.ProviderCommand
import de.solidblocks.cloud.admin.cli.provider.ProviderCreateAwsCommand
import de.solidblocks.cloud.admin.cli.provider.ProviderCreateCommand
import de.solidblocks.cloud.admin.cli.provider.ProviderCreateHetznerCloudCommand
import de.solidblocks.cloud.admin.cli.provider.ProviderCreateLibvirtCommand
import de.solidblocks.cloud.admin.cli.provider.ProviderGetCommand
import de.solidblocks.cloud.admin.cli.provider.ProviderListCommand
import de.solidblocks.cloud.admin.cli.server.ServerCommand
import de.solidblocks.cloud.admin.cli.server.ServerConnectCommand
import de.solidblocks.cloud.admin.cli.server.ServerConnectSshCommand
import de.solidblocks.cloud.admin.cli.servertype.ServerTypeCommand
import de.solidblocks.cloud.admin.cli.servertype.ServerTypeCreateCommand
import de.solidblocks.cloud.admin.cli.servertype.ServerTypeGetCommand
import de.solidblocks.cloud.admin.cli.servertype.ServerTypeListCommand
import de.solidblocks.cloud.admin.cli.tenant.TenantCommand
import de.solidblocks.cloud.admin.cli.tenant.TenantDeleteCommand
import de.solidblocks.cloud.admin.cli.tenant.TenantListCommand
import de.solidblocks.cloud.admin.cli.tenant.TenantRegisterCommand
import kotlinx.coroutines.runBlocking
import java.io.IOException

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
    // Lazy so commands that don't call the admin api (e.g. `login`) work without a token.
    val api: BlcksApiClient by lazy {
        BlcksApiClient(
            apiUrl,
            token ?: throw CliktError("an admin token is required for this command: pass --token or set BLCKS_TOKEN"),
        )
    }
}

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
            DomainCommand().subcommands(DomainVerifyCommand()),
            ProviderCommand().subcommands(
                ProviderCreateCommand(),
                ProviderCreateAwsCommand(),
                ProviderCreateHetznerCloudCommand(),
                ProviderCreateLibvirtCommand(),
                ProviderListCommand(),
                ProviderGetCommand(),
            ),
            ServerTypeCommand().subcommands(ServerTypeCreateCommand(), ServerTypeListCommand(), ServerTypeGetCommand()),
            ServerCommand().subcommands(ServerConnectCommand().subcommands(ServerConnectSshCommand())),
        ).main(args)
