package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.log.LogContext
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import kotlinx.coroutines.runBlocking
import kotlin.reflect.KClass

private typealias AnyLookup = BaseResourceLookup<BaseInfrastructureResourceRuntime>

private typealias AnyLookupProvider = ResourceLookupProvider<AnyLookup, BaseInfrastructureResourceRuntime>

/**
 * Provisioner context for tests, resolving nested lookups through the given providers -
 * the provisioners under test usually are their own lookup providers. Serves every
 * context flavor, so one instance can be handed to lookup, diff, apply and destroy.
 */
open class TestProvisionerContext(
    private val lookupProviders: List<ResourceLookupProvider<*, *>>,
    private val attributes: List<Any> = emptyList(),
) : ProvisionerLookupContext,
    ProvisionerDiffContext,
    ProvisionerApplyContext,
    ProvisionerDestroyContext {
    override val log: LogContext get() = TestLogContext

    override fun hasPendingChange(resource: BaseResource) = false

    override fun <T : Any> attribute(type: KClass<T>): T? = attributes.firstOrNull { type.java.isInstance(it) }?.let { type.java.cast(it) }

    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType? {
        val provider =
            lookupProviders.singleOrNull { it.supportedLookupType == lookup::class }
                ?: throw RuntimeException("no lookup provider for '${lookup::class.qualifiedName}'")

        @Suppress("UNCHECKED_CAST")
        // Resolved through this same context, not a stub: a provider whose lookup depends on
        // another (a subnet on its network) has to reach the other providers too.
        return runBlocking {
            (provider as AnyLookupProvider).lookup(lookup as AnyLookup, this@TestProvisionerContext)
        } as RuntimeType?
    }
}

typealias TestApplyContext = TestProvisionerContext
