package de.solidblocks.backend.tenant

import de.solidblocks.model.entities.TenantName
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.tenants.TenantEntity
import de.solidblocks.model.tenants.TenantsRepository
import org.springframework.stereotype.Service

/** Owns the `Tenant` entity; the only code that talks to [TenantsRepository]. */
@Service
class TenantService(
    private val tenantsRepository: TenantsRepository,
) {
    fun create(
        name: String,
        permissions: ResourcePermissions,
    ): TenantEntity = tenantsRepository.create(name, permissions)

    fun getByName(
        name: TenantName,
        permissions: ResourcePermissions,
    ): TenantEntity? = tenantsRepository.get(name, permissions)
}
