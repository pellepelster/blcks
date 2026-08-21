package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.log.LogContext
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup

interface ProvisionerLookupContext {
    fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType?
}

fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> ProvisionerLookupContext.ensureLookup(
    lookup: ResourceLookupType,
) = lookup(lookup) ?: throw RuntimeException("${lookup.logText()} not found")

interface ProvisionerLogContext {
    val log: LogContext
}

interface ProvisionerDiffContext :
    ProvisionerLookupContext,
    ProvisionerLogContext {
    /**
     * Whether an earlier diff in the same run already found changes for [resource] - a
     * dependent resource then reports a change without needing its own comparison.
     */
    fun hasPendingChange(resource: BaseResource): Boolean
}

interface ProvisionerApplyContext :
    ProvisionerLookupContext,
    ProvisionerLogContext

interface ProvisionerDestroyContext :
    ProvisionerLookupContext,
    ProvisionerLogContext
