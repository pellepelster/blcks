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
