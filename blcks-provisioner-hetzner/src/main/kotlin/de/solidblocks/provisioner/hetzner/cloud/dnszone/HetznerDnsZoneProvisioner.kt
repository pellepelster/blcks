package de.solidblocks.provisioner.hetzner.cloud.dnszone

import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.lookup.ListableResourceLookupProvider
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.provisioner.hetzner.cloud.BaseHetznerProvisioner

class HetznerDnsZoneProvisioner(
    api: HetznerApi,
) : BaseHetznerProvisioner(api),
    ResourceLookupProvider<HetznerDnsZoneLookup, HetznerDnsZoneRuntime>,
    ListableResourceLookupProvider<HetznerDnsZoneLookup> {
    constructor(hcloudToken: String) : this(HetznerApi(hcloudToken))

    override suspend fun lookup(
        lookup: HetznerDnsZoneLookup,
        context: ProvisionerLookupContext,
    ): HetznerDnsZoneRuntime? {
        val zone = api.dnsZones.get(lookup.name) ?: return null

        return HetznerDnsZoneRuntime(
            zone.zone.id,
            zone.zone.name,
        )
    }

    override suspend fun list() = api.dnsZones.list().map { HetznerDnsZoneLookup(it.name) }

    override val supportedLookupType = HetznerDnsZoneLookup::class
}
