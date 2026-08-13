package de.solidblocks.core.lookup

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime

class SecretRuntime(
    val value: String,
) : BaseInfrastructureResourceRuntime() {
    // logText() defaults to toString(); keep the plaintext out of both
    override fun toString() = "SecretRuntime(value=***)"
}
