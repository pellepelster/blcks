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

fun ProvisionerLookupContext.ensureDataVolumeDevice(server: BaseResourceLookup<out ServerResourceRuntime>) =
    ensureLookup(server).dataVolumeDevice
        ?: throw RuntimeException("${server.logText()} has no storage volume to mount")

interface ProvisionerRunContext {
    fun <T : Any> attribute(type: KClass<T>): T? = null
}

inline fun <reified T : Any> ProvisionerRunContext.attribute(): T? = attribute(T::class)

interface ProvisionerDiffContext :
    ProvisionerLookupContext,
    ProvisionerRunContext {
    fun hasPendingChange(resource: BaseResource): Boolean
}

interface ProvisionerApplyContext :
    ProvisionerLookupContext,
    ProvisionerRunContext

interface ProvisionerDestroyContext :
    ProvisionerLookupContext,
    ProvisionerRunContext
