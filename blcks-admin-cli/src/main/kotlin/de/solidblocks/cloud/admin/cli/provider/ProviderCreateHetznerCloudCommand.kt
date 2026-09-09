package de.solidblocks.cloud.admin.cli.provider

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.api.model.CreateHetznerCloudProviderRequest
import de.solidblocks.cloud.admin.cli.callApi

class ProviderCreateHetznerCloudCommand :
    CliktCommand(
        name = "create-hetzner-cloud",
        help = "Create a hetzner-cloud provider together with its API token",
    ) {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Provider name").required()

    // Taken from the environment by default so the token never shows up in the process
    // list of whoever runs this (the seed task pipes it in from `pass`).
    private val apiKey by option(
        "--api-key",
        envvar = "BLCKS_HCLOUD_API_TOKEN",
        help = "Hetzner Cloud API token (defaults to the BLCKS_HCLOUD_API_TOKEN environment variable)",
    ).required()

    // Optional: a provider with none is labelled by its name alone in the console.
    private val description by option("--description", help = "What the console shows for this provider")

    override fun run() {
        val response =
            callApi {
                context.api.hetznerCloudProvider.adminCreateHetznerCloudProvider(
                    CreateHetznerCloudProviderRequest(name = name, apiKey = apiKey, description = description),
                )
            }
        echo(providerCreated(response.name, response.type, response.description))
    }
}
