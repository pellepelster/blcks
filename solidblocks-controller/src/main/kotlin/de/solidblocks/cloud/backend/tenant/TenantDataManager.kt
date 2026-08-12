package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId

/**
 * A system outside the database that stores data for a tenant, and can wipe it. The
 * admin wipe ([TenantsService.delete]) runs every manager before it touches the
 * database, and only purges the rows once all of them reported success — the rows are
 * what a retry needs to find the external data again.
 *
 * Both keys are offered because systems key their data differently: the page storage by
 * the tenant's resource id, Keycloak by its name. Every implementation answers for both,
 * returning true for the key it stores nothing under — deliberately, rather than by
 * inheriting a default, so that a new manager cannot silently skip a key it does use.
 *
 * Implementations are idempotent: nothing left to delete is success, not an error.
 */
interface TenantDataManager {
    /** Names the system in wipe logs and failure messages. */
    val system: String

    /** Removes what this system stores under the tenant's resource id. */
    fun deleteTenantData(resourceId: TenantResourceId): Boolean

    /** Removes what this system stores under the tenant's name. */
    fun deleteTenantData(name: TenantName): Boolean
}
