package de.solidblocks.cloud.admin.cli.server

import com.github.ajalt.clikt.core.CliktCommand

class ServerCommand : CliktCommand(name = "server", help = "Server administration commands") {
    override fun run() = Unit
}

class ServerConnectCommand : CliktCommand(name = "connect", help = "Open a connection to a server") {
    override fun run() = Unit
}
