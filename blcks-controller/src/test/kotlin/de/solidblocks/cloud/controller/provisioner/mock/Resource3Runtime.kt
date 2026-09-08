package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.ServerResourceRuntime

data class Resource3Runtime(
    val name: String,
    override val ipAddress: String?,
) : BaseInfrastructureResourceRuntime(),
    ServerResourceRuntime {
    override val sshUser = "root"
}
