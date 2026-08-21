package de.solidblocks.provisioner.hetzner.cloud.dnsrecord

import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import de.solidblocks.provisioner.hetzner.cloud.dnszone.HetznerDnsZoneLookup

class HetznerDnsRecordLookup(
    name: String,
    val zone: HetznerDnsZoneLookup,
) : InfrastructureResourceLookup<HetznerDnsRecordRuntime>(name, emptySet()) {
    override fun logText() = "DNS record '$name.${zone.name}'"
}
