package de.solidblocks.core.lookup

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime

class SecretRuntime(
    val value: String,
) : BaseInfrastructureResourceRuntime() {
    override fun toString() = "SecretRuntime(value=***)"
}
