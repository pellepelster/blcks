package de.solidblocks.cloud.admin.cli.domain

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

class DomainVerifyCommand :
    CliktCommand(
        name = "verify",
        help =
            "Mark a tenant's domain verified without its TXT record, for a domain the tenant is " +
                "known to control. Refused when another tenant holds the domain verified",
    ) {
    private val context by requireObject<CliContext>()

    private val tenant by option("--tenant", help = "Tenant name").required()

    private val name by option("--name", help = "Domain name").required()

    override fun run() {
        val domain = callApi { context.api.admin.adminVerifyDomain(tenant, name) }
        echo("domain '${domain.name}' of tenant '$tenant' verified at ${domain.verified}")
    }
}
