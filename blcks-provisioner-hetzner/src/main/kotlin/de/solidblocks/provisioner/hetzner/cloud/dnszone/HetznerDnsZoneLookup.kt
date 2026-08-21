package de.solidblocks.provisioner.hetzner.cloud.dnszone

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class HetznerDnsZoneLookup(
    name: String,
) : BaseResourceLookup<HetznerDnsZoneRuntime>(name, emptySet()) {
    override fun logText() = "DNS zone '$name'"
}
