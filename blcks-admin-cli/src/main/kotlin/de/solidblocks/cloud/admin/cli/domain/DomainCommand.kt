package de.solidblocks.cloud.admin.cli.domain

import com.github.ajalt.clikt.core.CliktCommand

class DomainCommand : CliktCommand(name = "domain", help = "Domain administration commands") {
    override fun run() = Unit
}
