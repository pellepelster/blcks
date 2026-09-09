package de.solidblocks.cloud.admin.cli.provider

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

class ProviderListCommand : CliktCommand(name = "list", help = "List all providers") {
    private val context by requireObject<CliContext>()

    override fun run() {
        val response = callApi { context.api.admin.adminListProviders() }
        response.forEach { echo(providerLine(it.name, it.type, it.description)) }
    }
}
