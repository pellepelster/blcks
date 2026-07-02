package de.solidblocks.cloud.backend.provisioner

import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.lookup.BaseResourceLookupProvider
import de.solidblocks.cloud.api.provisioner.BaseResourceProvisioner
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import de.solidblocks.cloud.provisioner.BaseProvisionersRegistry
import org.springframework.stereotype.Component

class ProvisionersRegistry(
    resourceLookupProviders: List<ResourceLookupProvider<*, *>> = emptyList(),
    resourceProvisioners: List<ResourceProvisioner<*, *, *>> = emptyList(),
) : BaseProvisionersRegistry<ProvisionerDiffContext, ProvisionerApplyContext, ProvisionerDestroyContext, ProvisionerLookupContext>(
        (
            resourceLookupProviders as List<
                BaseResourceLookupProvider<
                    InfrastructureResourceLookup<BaseInfrastructureResourceRuntime>,
                    BaseInfrastructureResourceRuntime,
                    ProvisionerLookupContext,
                >,
            >
        ),
        @Suppress("UNCHECKED_CAST")
        (
            resourceProvisioners as List<
                BaseResourceProvisioner<
                    BaseInfrastructureResource<BaseInfrastructureResourceRuntime>,
                    BaseInfrastructureResourceRuntime,
                    ProvisionerDiffContext,
                    ProvisionerApplyContext,
                >,
            >
        ),
    )
