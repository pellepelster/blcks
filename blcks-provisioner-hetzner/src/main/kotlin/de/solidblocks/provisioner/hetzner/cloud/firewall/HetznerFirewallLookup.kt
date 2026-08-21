package de.solidblocks.provisioner.hetzner.cloud.firewall

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class HetznerFirewallLookup(
    name: String,
) : BaseResourceLookup<HetznerFirewallRuntime>(name, emptySet()) {
    override fun logText() = "firewall '$name'"
}
