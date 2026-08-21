package de.solidblocks.cloud.admin.cli.servertype

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

class ServerTypeListCommand : CliktCommand(name = "list", help = "List all server types") {
    private val context by requireObject<CliContext>()

    override fun run() {
        val response = callApi { context.api.admin.adminListServerTypes() }
        response.forEach { echo("${it.name}  ${it.provider}  ${it.cpus}cpu  ${it.memory}MB  ${it.diskSize}GB ${it.diskType}") }
    }
}
