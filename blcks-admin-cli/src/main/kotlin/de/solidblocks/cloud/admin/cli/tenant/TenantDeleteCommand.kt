package de.solidblocks.cloud.admin.cli.tenant

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.flag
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

    private val force by
        option(
            "--force",
            help =
                "Wipe the tenant now instead of asking for its delete. What the tenant provisioned " +
                    "stays at its providers, so this is for a tenant that has nothing running",
        ).flag()

    override fun run() {
        callApi { context.api.admin.adminDeleteTenant(name, force) }
        echo(if (force) "wiped tenant '$name'" else "delete requested for tenant '$name'")
    }
}
