package de.solidblocks.cloud.admin.cli.tenant

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

class TenantListCommand : CliktCommand(name = "list", help = "List all tenants") {
    private val context by requireObject<CliContext>()

    override fun run() {
        val response = callApi { context.api.admin.adminListTenants() }
        response.forEach { echo("${it.name}  ${it.resourceId}  ${it.status}  ${it.health}") }
    }
}
