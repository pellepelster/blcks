package de.solidblocks.provisioner.hetzner.cloud.network

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class HetznerNetworkLookup(
    name: String,
) : BaseResourceLookup<HetznerNetworkRuntime>(name, emptySet()) {
    override fun logText() = "network '$name'"
}
