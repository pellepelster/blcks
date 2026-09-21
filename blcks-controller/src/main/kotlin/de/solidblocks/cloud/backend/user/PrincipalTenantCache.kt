package de.solidblocks.cloud.backend.user

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component

/** The tenant a token acts in, which is what its two reads resolve to. */
data class PrincipalTenant(
    val id: TenantId,
    val name: TenantName,
)

/**
 * The tenant of a token, answered out of memory.
 *
 * Every authenticated request resolves the same pair (see [SolidblocksJwtAuthenticationConverter]):
 * the tenant the groups of the token name, and the user its subject belongs to. Asked of the
 * database each time, a reader who opens a page pays two rows for every request the page makes.
 *
 * Only a resolution that holds is kept. A refusal throws, and Spring's cache keeps no exception,
 * so a subject this side has not seen yet is refused now and resolved as soon as it is registered.
 *
 * What a kept answer can outlive is the wipe of a tenant, which is the only thing that removes a
 * user or a tenant row. [forget] is called there, and [CacheConfiguration.PRINCIPAL_TENANTS] bounds
 * the rest. It cannot outlive the token itself: the signature and the expiry are checked before
 * this is asked, so nothing here lets an expired token in.
 *
 * The key holds the subject of the token. It stays in this process, it reaches no log line, and
 * the `users` table holds the same value.
 *
 * Its own bean rather than a method of the converter, because Spring's cache runs in a proxy and a
 * call a bean makes to itself does not pass one. It reads the repositories rather than the two
 * services, which only delegate, so that the wipe can call [forget] without a cycle.
 *
 * Beside the user rather than beside the converter: it needs no Keycloak wiring, and a test context
 * leaves the whole `backend.security` package out for the wiring that package does need.
 */
@Component
class PrincipalTenantCache(
    private val tenantsRepository: TenantsRepository,
    private val userRepository: UserRepository,
) {
    /**
     * The tenant [tenantName] stands for, once the user of [subject] is known to belong to it.
     *
     * Throws when the token is not to be served, which is what the converter turns into its one
     * denial. No reason names the subject: a subject identifies a person, and every reason reaches
     * the log.
     */
    @Cacheable(CacheConfiguration.PRINCIPAL_TENANTS, key = "#subject + '/' + #tenantName.name")
    fun resolve(
        subject: String,
        tenantName: TenantName,
    ): PrincipalTenant {
        val tenant =
            tenantsRepository.get(tenantName, adminPermissions())
                ?: throw IllegalStateException("no tenant '${tenantName.name}' exists here")

        // The tenant the token claims is only half the answer: the group naming it lives in
        // Keycloak, and every request read under these permissions reads that tenant's data.
        // Registration writes the user on both sides at once, so the row is what says the
        // caller really is a member - a token whose group was changed (or minted for a user
        // this side never saw) is denied here rather than served another tenant's data.
        val user =
            userRepository.getBySub(subject)
                ?: throw IllegalStateException("no user is registered here for the subject of a token naming '${tenantName.name}'")

        check(user.tenant == tenant.id) {
            "the user of the token belongs to another tenant than the '${tenantName.name}' it names"
        }

        return PrincipalTenant(tenant.id, tenant.name)
    }

    /** Drops every kept answer. Called by the wipe of a tenant, which removes its users with it. */
    @CacheEvict(CacheConfiguration.PRINCIPAL_TENANTS, allEntries = true)
    fun forget() {
        // the annotation does the work
    }
}
