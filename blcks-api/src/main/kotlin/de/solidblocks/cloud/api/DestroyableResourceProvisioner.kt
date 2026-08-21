package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup

interface DestroyableResourceProvisioner<LookupType : InfrastructureResourceLookup<*>> {
    suspend fun destroy(
        lookup: LookupType,
        context: ProvisionerDestroyContext,
    ): Boolean
}
