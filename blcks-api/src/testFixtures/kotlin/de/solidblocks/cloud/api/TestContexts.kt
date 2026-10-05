package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import kotlin.reflect.KClass

object TestLookupContext : ProvisionerLookupContext {
    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType? = null
}

object TestDiffContext : ProvisionerDiffContext {
    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType? = null

    override fun hasPendingChange(resource: BaseResource) = false
}

object TestDestroyContext : ProvisionerDestroyContext {
    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType? = null
}

class TestRuntimeContext(
    private val runtime: Any,
    private val others: Map<KClass<*>, Any?> = emptyMap(),
) : ProvisionerLookupContext {
    @Suppress("UNCHECKED_CAST")
    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType) =
        (if (others.containsKey(lookup::class)) others[lookup::class] else runtime) as RuntimeType?
}
