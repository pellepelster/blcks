package de.solidblocks.cloud.admin.cli.admin

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.callApi

class AdminWhoamiCommand : CliktCommand(name = "whoami", help = "Show the principal the admin token authenticates as") {
    private val context by requireObject<CliContext>()

    override fun run() {
        val response = callApi { context.api.admin.adminWhoami() }
        echo(response.principal)
    }
}
