package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import kotlinx.coroutines.runBlocking

private typealias AnyLookup = InfrastructureResourceLookup<BaseInfrastructureResourceRuntime>

private typealias AnyLookupProvider = ResourceLookupProvider<AnyLookup, BaseInfrastructureResourceRuntime>

class TestApplyContext(
    private val lookupProviders: List<ResourceLookupProvider<*, *>>,
) : ProvisionerApplyContext {
    override fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(
        lookup: ResourceLookupType,
    ): RuntimeType? {
        val provider =
            lookupProviders.singleOrNull { it.supportedLookupType == lookup::class }
                ?: throw RuntimeException("no lookup provider for '${lookup::class.qualifiedName}'")

        @Suppress("UNCHECKED_CAST")
        return runBlocking {
            (provider as AnyLookupProvider).lookup(lookup as AnyLookup, TestLookupContext)
        } as RuntimeType?
    }
}
