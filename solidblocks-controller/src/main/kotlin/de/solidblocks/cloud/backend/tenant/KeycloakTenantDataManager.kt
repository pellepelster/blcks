package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.keycloak.KeycloakManager
import org.springframework.stereotype.Component

/**
 * The tenant's Keycloak side of the wipe: the group named after the tenant, with all
 * its members. Adapts [KeycloakManager] rather than extending it, because that class
 * lives in a module that knows nothing of the blcks model — and stays the only code
 * that talks to the Keycloak admin client.
 */
@Component
class KeycloakTenantDataManager(
    private val keycloakManager: KeycloakManager,
) : TenantDataManager {
    override val system = "keycloak"

    /** Nothing is stored under a tenant's resource id; the group is keyed by name. */
    override fun deleteTenantData(resourceId: TenantResourceId) = true

    override fun deleteTenantData(name: TenantName) = keycloakManager.deleteGroupWithMembers(name.name)
}
