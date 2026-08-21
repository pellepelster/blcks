package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import kotlin.reflect.KClass

interface ResourceLookupProvider<
    ResourceLookupType : InfrastructureResourceLookup<RuntimeType>,
    RuntimeType : BaseInfrastructureResourceRuntime,
> {
    suspend fun lookup(
        lookup: ResourceLookupType,
        context: ProvisionerLookupContext,
    ): RuntimeType?

    val supportedLookupType: KClass<*>
}
