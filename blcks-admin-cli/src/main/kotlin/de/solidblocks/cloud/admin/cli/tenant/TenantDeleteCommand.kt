package de.solidblocks.cloud.admin.cli.tenant

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

class TenantDeleteCommand :
    CliktCommand(
        name = "delete",
        help =
            "Request the delete of a tenant. The controller destroys what the tenant provisioned, " +
                "then removes all its data, including the Keycloak users and group",
    ) {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Tenant / organization name").required()

    override fun run() {
        callApi { context.api.admin.adminRequestTenantDeletion(name) }
        echo("delete requested for tenant '$name'")
    }
}
