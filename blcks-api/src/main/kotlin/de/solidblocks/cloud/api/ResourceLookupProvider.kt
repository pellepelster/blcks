package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import kotlin.reflect.KClass

interface ResourceLookupProvider<
    ResourceLookupType : BaseResourceLookup<RuntimeType>,
    RuntimeType : BaseInfrastructureResourceRuntime,
> {
    suspend fun lookup(
        lookup: ResourceLookupType,
        context: ProvisionerLookupContext,
    ): RuntimeType?

    val supportedLookupType: KClass<*>
}
