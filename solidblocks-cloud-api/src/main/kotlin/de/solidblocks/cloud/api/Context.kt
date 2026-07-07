package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup

interface ProvisionerLookupContext

interface ProvisionerDiffContext

interface ProvisionerApplyContext {

    fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType?

}

fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> ProvisionerApplyContext.ensureLookup(
    lookup: ResourceLookupType
) = lookup(lookup) ?: throw RuntimeException("${lookup.logText()} not found")


interface ProvisionerDestroyContext
