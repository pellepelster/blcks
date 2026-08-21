package de.solidblocks.provisioner.hetzner.cloud.network

import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup

class HetznerNetworkLookup(
    name: String,
) : InfrastructureResourceLookup<HetznerNetworkRuntime>(name, emptySet()) {
    override fun logText() = "network '$name'"
}
