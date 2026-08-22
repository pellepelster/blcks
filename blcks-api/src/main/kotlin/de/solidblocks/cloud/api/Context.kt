package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.log.LogContext
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import kotlin.reflect.KClass

interface ProvisionerLookupContext {
    fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType?
}

fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> ProvisionerLookupContext.ensureLookup(lookup: ResourceLookupType) =
    lookup(lookup) ?: throw RuntimeException("${lookup.logText()} not found")

interface ProvisionerLogContext {
    val log: LogContext
}

/**
 * Per-run data the run's owner handed every provisioner, keyed by type - the identity an ansible
 * run reports under, for example. On the context rather than the provisioner because it is runtime
 * state of the run, not configuration of the provisioner: the provisioners stay stateless
 * singletons, and only ones holding a per-run resource (a client built around a credential) are
 * built per run. Null when the run carries nothing of that type - absence is meaningful, so
 * callers choose their own fallback.
 */
interface ProvisionerRunContext {
    fun <T : Any> attribute(type: KClass<T>): T? = null
}

inline fun <reified T : Any> ProvisionerRunContext.attribute(): T? = attribute(T::class)

interface ProvisionerDiffContext :
    ProvisionerLookupContext,
    ProvisionerLogContext,
    ProvisionerRunContext {
    /**
     * Whether an earlier diff in the same run already found changes for [resource] - a
     * dependent resource then reports a change without needing its own comparison.
     */
    fun hasPendingChange(resource: BaseResource): Boolean
}

interface ProvisionerApplyContext :
    ProvisionerLookupContext,
    ProvisionerLogContext,
    ProvisionerRunContext

interface ProvisionerDestroyContext :
    ProvisionerLookupContext,
    ProvisionerLogContext,
    ProvisionerRunContext
