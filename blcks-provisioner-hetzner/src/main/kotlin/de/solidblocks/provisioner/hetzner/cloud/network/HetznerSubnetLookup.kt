package de.solidblocks.provisioner.hetzner.cloud.network

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class HetznerSubnetLookup(
    name: String,
    val network: HetznerNetworkLookup,
) : BaseResourceLookup<HetznerSubnetRuntime>(name, setOf(network)) {
    override fun logText() = "subnet '$name'"
}
