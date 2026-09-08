package de.solidblocks.cloud.admin.cli.servertype

import com.github.ajalt.clikt.core.CliktCommand

class ServerTypeCommand : CliktCommand(name = "server-type", help = "Server type administration commands") {
    override fun run() = Unit
}
