package de.solidblocks.cloud.admin.cli.tenant

import com.github.ajalt.clikt.core.CliktCommand

class TenantCommand : CliktCommand(name = "tenant", help = "Tenant administration commands") {
    override fun run() = Unit
}
