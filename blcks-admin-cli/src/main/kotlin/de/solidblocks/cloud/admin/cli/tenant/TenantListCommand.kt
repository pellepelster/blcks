package de.solidblocks.cloud.admin.cli.tenant

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

private const val PAGE_SIZE = 200

class TenantListCommand : CliktCommand(name = "list", help = "List all tenants") {
    private val context by requireObject<CliContext>()

    override fun run() {
        var page = 0

        while (true) {
            val answer = callApi { context.api.admin.adminListTenants(page = page, pageSize = PAGE_SIZE) }
            answer.items.forEach { echo("${it.name}  ${it.resourceId}  ${it.status}  ${it.health}") }

            if (answer.items.size < PAGE_SIZE) {
                return
            }
            page++
        }
    }
}
