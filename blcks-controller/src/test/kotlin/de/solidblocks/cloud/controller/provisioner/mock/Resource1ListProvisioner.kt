package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.lookup.ListableResourceLookupProvider

class Resource1ListProvisioner(
    val items: List<Resource1Lookup> = emptyList(),
) : ResourceLookupProvider<Resource1Lookup, Resource1Runtime>,
    ListableResourceLookupProvider<Resource1Lookup> {
    override suspend fun lookup(
        lookup: Resource1Lookup,
        context: ProvisionerLookupContext,
    ) = items.firstOrNull { it.name == lookup.name }?.let { Resource1Runtime(it.name) }

    override suspend fun list(): List<Resource1Lookup> = items

    override val supportedLookupType = Resource1Lookup::class
}
