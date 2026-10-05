package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseResourceLookup

interface DestroyableResourceProvisioner<LookupType : BaseResourceLookup<*>> {
    val destroysWithoutLookup: Boolean get() = false

    suspend fun destroy(
        lookup: LookupType,
        context: ProvisionerDestroyContext,
    ): Boolean
}
