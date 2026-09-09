package de.solidblocks.cloud.admin.cli.provider

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.api.model.CreateLibvirtProviderRequest
import de.solidblocks.cloud.admin.cli.callApi

/** Unlike the hetzner one this provider has no credentials: it is the host the controller runs on. */
class ProviderCreateLibvirtCommand :
    CliktCommand(
        name = "create-libvirt",
        help = "Create a libvirt provider, which runs its machines on the controller's own host",
    ) {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Provider name").required()

    // Optional: a provider with none is labelled by its name alone in the console.
    private val description by option("--description", help = "What the console shows for this provider")

    override fun run() {
        val response =
            callApi {
                context.api.libvirtProvider.adminCreateLibvirtProvider(
                    CreateLibvirtProviderRequest(name = name, description = description),
                )
            }
        echo(providerCreated(response.name, response.type, response.description))
    }
}
