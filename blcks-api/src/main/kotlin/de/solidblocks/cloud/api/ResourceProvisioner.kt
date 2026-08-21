package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import kotlin.reflect.KClass

interface ResourceProvisioner<
    ResourceType : BaseInfrastructureResource<RuntimeType>,
    RuntimeType : BaseInfrastructureResourceRuntime,
    LookupType : InfrastructureResourceLookup<RuntimeType>,
> {
    suspend fun diff(
        resource: ResourceType,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff>

    suspend fun apply(
        resource: ResourceType,
        context: ProvisionerApplyContext,
    ): Result<RuntimeType>

    val supportedLookupType: KClass<*>

    val supportedResourceType: KClass<*>
}
