package de.solidblocks.cloud.admin.cli.admin

import com.github.ajalt.clikt.core.CliktCommand

class AdminCommand : CliktCommand(name = "admin", help = "Admin API commands") {
    override fun run() = Unit
}
