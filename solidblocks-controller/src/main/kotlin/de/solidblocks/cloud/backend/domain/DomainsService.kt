package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.validation.validateDomainName
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.entities.DomainId
import de.solidblocks.cloud.model.entities.DomainName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Owns the `Domain` entity; the only code that talks to [DomainsRepository]. */
@Service
class DomainsService(
    private val repository: DomainsRepository,
) {
    fun validate(name: String) = validateDomainName(name)

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): DomainEntity {
        // Domain names are case-insensitive (RFC 1035), store the canonical lowercase form.
        val canonicalName = name.trim().lowercase()

        val formatErrors = validate(canonicalName)
        if (formatErrors.isNotEmpty()) {
            throw ValidationErrorsException(formatErrors)
        }

        // Uniqueness is global across all tenants, only meaningful once the input is well-formed.
        if (repository.existsAnywhere(DomainName(canonicalName))) {
            throw ValidationErrorsException(
                listOf(ErrorMessage("NAME_TAKEN", "name", "this domain is already registered")),
            )
        }

        return repository.create(tenant, canonicalName, permissions)
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<DomainEntity> = repository.list(tenant, permissions)

    fun get(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainEntity? = repository.get(id, permissions)
}
