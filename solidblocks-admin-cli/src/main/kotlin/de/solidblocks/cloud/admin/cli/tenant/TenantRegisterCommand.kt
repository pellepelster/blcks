package de.solidblocks.cloud.admin.cli.tenant

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.api.model.AdminRegisterRequest
import de.solidblocks.cloud.admin.cli.callApi

class TenantRegisterCommand :
    CliktCommand(name = "register", help = "Register a tenant and its initial user (skips the activation flow)") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Tenant / organization name").required()
    private val email by option("--email", help = "Login email of the initial user").required()
    private val password by option("--password", help = "Password of the initial user").required()

    override fun run() {
        val response =
            callApi {
                context.api.admin.adminRegister(
                    AdminRegisterRequest(
                        name = name,
                        email = email,
                        password = password,
                    ),
                )
            }
        echo("registered tenant '${response.name}' (${response.email})")
    }
}
