package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseResourceLookup

interface DestroyableResourceProvisioner<LookupType : BaseResourceLookup<*>> {
    suspend fun destroy(
        lookup: LookupType,
        context: ProvisionerDestroyContext,
    ): Boolean
}
