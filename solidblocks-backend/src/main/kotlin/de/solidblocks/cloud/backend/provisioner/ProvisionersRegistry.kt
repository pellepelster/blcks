package de.solidblocks.cloud.backend.provisioner

import de.solidblocks.cloud.api.lookup.BaseResourceLookupProvider
import de.solidblocks.cloud.api.provisioner.BaseResourceProvisioner
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import de.solidblocks.cloud.backend.api.*
import de.solidblocks.cloud.provisioner.BaseProvisionersRegistry

class ProvisionersRegistry(
    resourceLookupProviders: List<ResourceLookupProvider<*, *>> = emptyList(),
    resourceProvisioners: List<ResourceProvisioner<*, *, *>> = emptyList(),
) : BaseProvisionersRegistry<ProvisionerDiffContext, ProvisionerApplyContext, ProvisionerDestroyContext, ProvisionerLookupContext>(
    (resourceLookupProviders as List<BaseResourceLookupProvider<InfrastructureResourceLookup<BaseInfrastructureResourceRuntime>, BaseInfrastructureResourceRuntime, ProvisionerLookupContext>>),
    @Suppress("UNCHECKED_CAST")
    (resourceProvisioners as List<BaseResourceProvisioner<BaseInfrastructureResource<BaseInfrastructureResourceRuntime>, BaseInfrastructureResourceRuntime, ProvisionerDiffContext, ProvisionerApplyContext>>),
) {
}