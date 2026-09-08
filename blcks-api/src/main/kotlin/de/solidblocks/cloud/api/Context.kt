package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import kotlin.reflect.KClass

interface ProvisionerLookupContext {
    fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType?
}

fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> ProvisionerLookupContext.ensureLookup(lookup: ResourceLookupType) =
    lookup(lookup) ?: throw RuntimeException("${lookup.logText()} not found")

/**
 * The device [server]'s storage volume is attached at. Every machine gets one, so a runtime
 * reporting none is a broken machine, and a volume root that is silently a local directory takes
 * everything written to it when the machine goes. Insisting here keeps that out of every caller.
 */
fun ProvisionerLookupContext.ensureDataVolumeDevice(server: BaseResourceLookup<out ServerResourceRuntime>) =
    ensureLookup(server).dataVolumeDevice
        ?: throw RuntimeException("${server.logText()} has no storage volume to mount")

/**
 * Per-run data the run's owner handed every provisioner, keyed by type, such as the identity an
 * ansible run reports under. On the context rather than the provisioner, because it is state of the
 * run: the provisioners stay stateless singletons, and only one holding a per-run resource is built
 * per run. Null when the run carries nothing of that type, so callers choose their own fallback.
 */
interface ProvisionerRunContext {
    fun <T : Any> attribute(type: KClass<T>): T? = null
}

inline fun <reified T : Any> ProvisionerRunContext.attribute(): T? = attribute(T::class)

interface ProvisionerDiffContext :
    ProvisionerLookupContext,
    ProvisionerRunContext {
    /**
     * Whether an earlier diff in the same run already found changes for [resource] - a
     * dependent resource then reports a change without needing its own comparison.
     */
    fun hasPendingChange(resource: BaseResource): Boolean
}

interface ProvisionerApplyContext :
    ProvisionerLookupContext,
    ProvisionerRunContext

interface ProvisionerDestroyContext :
    ProvisionerLookupContext,
    ProvisionerRunContext
