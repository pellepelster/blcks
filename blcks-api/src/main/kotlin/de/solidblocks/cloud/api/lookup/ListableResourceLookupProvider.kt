package de.solidblocks.cloud.api.lookup

import de.solidblocks.cloud.api.resources.BaseResourceLookup

/**
 * Optional capability for lookup providers that can enumerate all existing resources of their type.
 */
interface ListableResourceLookupProvider<LookupType : BaseResourceLookup<*>> {
    suspend fun list(): List<LookupType>
}
