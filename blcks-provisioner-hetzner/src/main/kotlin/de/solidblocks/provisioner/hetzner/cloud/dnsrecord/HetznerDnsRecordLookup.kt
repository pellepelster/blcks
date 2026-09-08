package de.solidblocks.provisioner.hetzner.cloud.dnsrecord

import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.provisioner.hetzner.cloud.dnszone.HetznerDnsZoneLookup

class HetznerDnsRecordLookup(
    name: String,
    val zone: HetznerDnsZoneLookup,
) : BaseResourceLookup<HetznerDnsRecordRuntime>(name, emptySet()) {
    override fun logText() = "DNS record '$name.${zone.name}'"
}
