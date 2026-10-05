package de.solidblocks.cloud.backend.user

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component

data class PrincipalTenant(
    val id: TenantId,
    val name: TenantName,
)

@Component
class PrincipalTenantCache(
    private val tenantsRepository: TenantsRepository,
    private val userRepository: UserRepository,
) {
    @Cacheable(CacheConfiguration.PRINCIPAL_TENANTS, key = "#subject + '/' + #tenantName.name")
    fun resolve(
        subject: String,
        tenantName: TenantName,
    ): PrincipalTenant {
        val tenant =
            tenantsRepository.get(tenantName, adminPermissions())
                ?: throw IllegalStateException("no tenant '${tenantName.name}' exists here")

        val user =
            userRepository.getBySub(subject)
                ?: throw IllegalStateException("no user is registered here for the subject of a token naming '${tenantName.name}'")

        check(user.tenant == tenant.id) {
            "the user of the token belongs to another tenant than the '${tenantName.name}' it names"
        }

        return PrincipalTenant(tenant.id, tenant.name)
    }

    @CacheEvict(CacheConfiguration.PRINCIPAL_TENANTS, allEntries = true)
    fun forget() {
    }
}
