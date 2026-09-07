package de.solidblocks.cloud.provisioner

import de.solidblocks.cloud.api.DestroyableResourceProvisioner
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.lookup.ListableResourceLookupProvider
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.runBlocking
import kotlin.reflect.KClass

private typealias AnyLookupProvider =
    ResourceLookupProvider<BaseResourceLookup<BaseInfrastructureResourceRuntime>, BaseInfrastructureResourceRuntime>

private typealias AnyProvisioner =
    ResourceProvisioner<
        BaseInfrastructureResource<BaseInfrastructureResourceRuntime>,
        BaseInfrastructureResourceRuntime,
        BaseResourceLookup<BaseInfrastructureResourceRuntime>,
    >

/**
 * Resolves the provisioner or lookup provider responsible for a resource. Providers are
 * registered star-projected and narrowed here: every provisioner only ever sees the
 * resource type it declares support for, so the casts hold by construction.
 */
class ProvisionersRegistry(
    val resourceLookupProviders: List<ResourceLookupProvider<*, *>> = emptyList(),
    val resourceProvisioners: List<ResourceProvisioner<*, *, *>> = emptyList(),
) {
    @Suppress("UNCHECKED_CAST")
    private val lookupProviders = resourceLookupProviders as List<AnyLookupProvider>

    @Suppress("UNCHECKED_CAST")
    private val provisioners = resourceProvisioners as List<AnyProvisioner>

    private val logger = KotlinLogging.logger {}

    private val provisionersByResourceType by lazy { provisioners.indexByUnique { it.supportedResourceType } }

    private val provisionersByLookupType by lazy { provisioners.indexByUnique { it.supportedLookupType } }

    private val lookupProvidersByType by lazy {
        (
            provisioners.filterIsInstance<AnyLookupProvider>() +
                lookupProviders
        ).distinctBy { it::class }
            .indexByUnique { it.supportedLookupType }
    }

    private fun <V> List<V>.indexByUnique(key: (V) -> KClass<*>): Map<KClass<*>, V> {
        val grouped = this.groupBy(key)
        grouped.forEach { (clazz, entries) ->
            if (entries.size > 1) {
                throw RuntimeException("expected one but found ${entries.size} instances for '${clazz.qualifiedName}'")
            }
        }
        return grouped.mapValues { it.value.single() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun provisioner(resource: BaseResource): AnyProvisioner {
        val provisioner =
            provisionersByResourceType[resource::class] ?: provisionersByLookupType[resource::class]
                ?: throw RuntimeException("no provisioner found for '${resource::class.qualifiedName}'")

        return provisioner
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <RuntimeType : BaseInfrastructureResourceRuntime, ResourceType : BaseInfrastructureResource<RuntimeType>> apply(
        resource: ResourceType,
        context: ProvisionerApplyContext,
    ): Result<RuntimeType> {
        val provisioner = provisioner(resource)
        logger.info {
            "creating ${resource.logText()} using provisioner ${provisioner::class.qualifiedName}"
        }

        return provisioner.apply(resource as BaseInfrastructureResource<BaseInfrastructureResourceRuntime>, context) as Result<RuntimeType>
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <ResourceType : BaseInfrastructureResource<*>> diff(
        resource: ResourceType,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> = provisioner(resource).diff(resource as BaseInfrastructureResource<BaseInfrastructureResourceRuntime>, context)

    /**
     * Whether the provisioner of [resource] can take it down again. A destroy that runs over a
     * whole group asks this first: a resource nobody can remove is a known gap to report, not a
     * failed removal to retry.
     */
    fun supportsDestroy(resource: BaseResource): Boolean = provisioner(resource) is DestroyableResourceProvisioner<*>

    /** See [DestroyableResourceProvisioner.destroysWithoutLookup]; false for a provisioner that cannot destroy at all. */
    fun destroysWithoutLookup(resource: BaseResource): Boolean =
        (provisioner(resource) as? DestroyableResourceProvisioner<*>)?.destroysWithoutLookup == true

    @Suppress("UNCHECKED_CAST")
    suspend fun <LookupType : BaseResourceLookup<*>> destroy(
        lookup: LookupType,
        context: ProvisionerDestroyContext,
    ): Boolean {
        val provisioner = provisioner(lookup)
        return if (provisioner is DestroyableResourceProvisioner<*>) {
            (provisioner as DestroyableResourceProvisioner<BaseResourceLookup<*>>).destroy(
                lookup,
                context,
            )
        } else {
            logger.warn { "${lookup.logText()} does not support destroy (${provisioner::class.qualifiedName})" }
            false
        }
    }

    fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(
        lookup: ResourceLookupType,
        context: ProvisionerLookupContext,
    ): RuntimeType? =
        runBlocking {
            val provider =
                lookupProvidersByType[lookup::class]
                    ?: throw RuntimeException("no lookup found for '${lookup::class.qualifiedName}'")

            @Suppress("UNCHECKED_CAST")
            provider.lookup(
                lookup as BaseResourceLookup<BaseInfrastructureResourceRuntime>,
                context,
            ) as RuntimeType?
        }

    @Suppress("UNCHECKED_CAST")
    suspend fun <LookupType : BaseResourceLookup<RuntimeType>, RuntimeType : BaseInfrastructureResourceRuntime> list(
        clazz: KClass<*>,
    ): List<LookupType> {
        val provider =
            lookupProvidersByType[clazz]
                ?: throw RuntimeException("no lookup provider found for '$clazz'")

        if (provider !is ListableResourceLookupProvider<*>) {
            throw RuntimeException("lookup provider for '$clazz' does not support list")
        }

        return (provider as ListableResourceLookupProvider<LookupType>).list()
    }
}
