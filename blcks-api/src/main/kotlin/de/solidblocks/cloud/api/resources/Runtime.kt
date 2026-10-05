package de.solidblocks.cloud.api.resources

import de.solidblocks.cloud.api.endpoint.Endpoint

abstract class BaseLabeledInfrastructureResourceRuntime(
    val labels: Map<String, String>,
) : BaseInfrastructureResourceRuntime()

abstract class BaseInfrastructureResourceRuntime {
    open fun logText(): String = this.toString()
}

interface ServerResourceRuntime {
    val ipAddress: String?

    val sshPort: Int get() = 22

    val sshUser: String

    val dataVolumeDevice: String? get() = null
}

interface EndpointResourceRuntime {
    val endpoints: List<Endpoint>
}
