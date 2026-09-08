package de.solidblocks.core.tenant

import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId

interface TenantDataManager {
    val system: String

    /** Removes what this system stores under the tenant's resource id. */
    fun deleteTenantData(resourceId: TenantResourceId): Boolean

    /** Removes what this system stores under the tenant's name. */
    fun deleteTenantData(name: TenantName): Boolean
}
