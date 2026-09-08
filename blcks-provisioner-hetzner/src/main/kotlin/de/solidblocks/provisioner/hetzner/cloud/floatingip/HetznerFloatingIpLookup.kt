package de.solidblocks.provisioner.hetzner.cloud.floatingip

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class HetznerFloatingIpLookup(
    name: String,
) : BaseResourceLookup<HetznerFloatingIpRuntime>(name, emptySet()) {
    override fun logText() = "floating IP '$name'"
}
