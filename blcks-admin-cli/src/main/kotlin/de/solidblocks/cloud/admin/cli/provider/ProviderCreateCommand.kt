package de.solidblocks.cloud.admin.cli.provider

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.api.model.AdminCreateProviderRequest
import de.solidblocks.cloud.admin.cli.callApi

class ProviderCreateCommand : CliktCommand(name = "create", help = "Create a provider") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Provider name").required()
    private val type by option("--type", help = "Provider type").required()

    override fun run() {
        val response =
            callApi { context.api.admin.adminCreateProvider(AdminCreateProviderRequest(name = name, type = type)) }
        echo("created provider '${response.name}' (${response.type})")
    }
}
