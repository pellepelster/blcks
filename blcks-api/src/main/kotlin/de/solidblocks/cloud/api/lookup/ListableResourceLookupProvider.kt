package de.solidblocks.cloud.api.lookup

import de.solidblocks.cloud.api.resources.BaseResourceLookup

interface ListableResourceLookupProvider<LookupType : BaseResourceLookup<*>> {
    suspend fun list(): List<LookupType>
}
