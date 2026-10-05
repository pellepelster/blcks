package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import kotlinx.coroutines.runBlocking
import kotlin.reflect.KClass

private typealias AnyLookup = BaseResourceLookup<BaseInfrastructureResourceRuntime>

private typealias AnyLookupProvider = ResourceLookupProvider<AnyLookup, BaseInfrastructureResourceRuntime>

open class TestProvisionerContext(
    private val lookupProviders: List<ResourceLookupProvider<*, *>>,
    private val attributes: List<Any> = emptyList(),
) : ProvisionerLookupContext,
    ProvisionerDiffContext,
    ProvisionerApplyContext,
    ProvisionerDestroyContext {
    override fun hasPendingChange(resource: BaseResource) = false

    override fun <T : Any> attribute(type: KClass<T>): T? = attributes.firstOrNull { type.java.isInstance(it) }?.let { type.java.cast(it) }

    override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType? {
        val provider =
            lookupProviders.singleOrNull { it.supportedLookupType == lookup::class }
                ?: throw RuntimeException("no lookup provider for '${lookup::class.qualifiedName}'")

        @Suppress("UNCHECKED_CAST")
        return runBlocking {
            (provider as AnyLookupProvider).lookup(lookup as AnyLookup, this@TestProvisionerContext)
        } as RuntimeType?
    }
}

typealias TestApplyContext = TestProvisionerContext
