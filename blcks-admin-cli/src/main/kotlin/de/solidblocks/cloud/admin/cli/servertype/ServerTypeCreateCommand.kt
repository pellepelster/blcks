package de.solidblocks.cloud.admin.cli.servertype

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.long
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.api.model.AdminCreateServerTypeRequest
import de.solidblocks.cloud.admin.cli.callApi

class ServerTypeCreateCommand : CliktCommand(name = "create", help = "Create a server type") {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Server type name").required()
    private val provider by option("--provider", help = "Name of the provider this server type belongs to").required()
    private val cpus by option("--cpus", help = "Number of virtual CPUs").int().required()
    private val memory by option("--memory", help = "Memory in MB").long().required()
    private val diskSize by option("--disk-size", help = "Disk size in GB").long().required()
    private val diskType by option("--disk-type", help = "Disk type (ssd or nvme)").default("ssd")

    override fun run() {
        val response =
            callApi {
                context.api.admin.adminCreateServerType(
                    AdminCreateServerTypeRequest(
                        name = name,
                        provider = provider,
                        cpus = cpus,
                        memory = memory,
                        diskSize = diskSize,
                        diskType = diskType,
                    ),
                )
            }
        echo(
            "created server type '${response.name}' (provider ${response.provider}, " +
                "${response.cpus} cpus, ${response.memory} MB, ${response.diskSize} GB ${response.diskType})",
        )
    }
}
