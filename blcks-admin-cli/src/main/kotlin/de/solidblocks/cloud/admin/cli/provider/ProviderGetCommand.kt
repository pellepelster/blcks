package de.solidblocks.cloud.admin.cli.provider

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

class ProviderGetCommand : CliktCommand(name = "get", help = "Show a provider by name") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Provider name").required()

    override fun run() {
        val response = callApi { context.api.admin.adminGetProvider(name) }
        echo(providerLine(response.name, response.type, response.description))
    }
}
