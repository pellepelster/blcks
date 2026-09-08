package de.solidblocks.cloud.admin.cli.servertype

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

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
