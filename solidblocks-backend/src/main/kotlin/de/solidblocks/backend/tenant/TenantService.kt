package de.solidblocks.backend.tenant

import de.solidblocks.backend.error.ErrorMessage
import de.solidblocks.backend.validation.nameErrors
import de.solidblocks.backend.validation.requireValidName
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
    /** Validates the tenant name with the shared name rules; returns the field errors, if any. */
    fun validateName(name: String): List<ErrorMessage> = nameErrors(name)

    fun create(
        name: String,
        permissions: ResourcePermissions,
    ): TenantEntity {
        // safety net: callers must validate the name first (see validateName)
        requireValidName(name)
        return tenantsRepository.create(name, permissions)
    }

    fun getByName(
        name: TenantName,
        permissions: ResourcePermissions,
    ): TenantEntity? = tenantsRepository.get(name, permissions)
}
