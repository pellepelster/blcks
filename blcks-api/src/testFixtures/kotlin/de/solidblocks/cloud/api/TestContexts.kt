package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import kotlin.reflect.KClass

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
 *
 * [others] answers the lookup types a block resolves besides the machine, by the class of the
 * lookup it is handed. A class mapped to null resolves to nothing, which is how a test says that
 * the resource behind it is gone.
 */
class TestRuntimeContext(
    private val runtime: Any,
    private val others: Map<KClass<*>, Any?> = emptyMap(),
) : ProvisionerLookupContext {
    @Suppress("UNCHECKED_CAST")
    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType) =
        (if (others.containsKey(lookup::class)) others[lookup::class] else runtime) as RuntimeType?
}
