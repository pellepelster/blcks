package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup

// Nested lookups resolve to "not found"; tests that need real lookups bring their own
// context (see TestApplyContext for a lookup-provider-driven implementation).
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

/**
 * Resolves every lookup to [runtime] - what a block that looks up the one machine it applies to
 * needs, without a lookup provider for that machine's type.
 */
class TestRuntimeContext(
    private val runtime: Any,
) : ProvisionerLookupContext {
    @Suppress("UNCHECKED_CAST")
    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType) =
        runtime as RuntimeType
}
