package de.solidblocks.cloud.admin.cli.tenant

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

/** How many tenants one request asks for; the largest page the API serves. */
private const val PAGE_SIZE = 200

class TenantListCommand : CliktCommand(name = "list", help = "List all tenants") {
    private val context by requireObject<CliContext>()

    /**
     * Every tenant of the installation, one line each.
     *
     * The endpoint answers a page, so the pages are walked until one comes back short of the size
     * asked for. An operator running `list` wants the whole installation, not a window of it.
     */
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
