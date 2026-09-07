package de.solidblocks.cloud.backend.security

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions

/**
 * The authenticated caller, from the validated JWT and resolved against the tenant and user stores.
 * [subject] and [email] are mandatory, the common first segment of [groups] has to name an existing
 * tenant, and [subject] has to be a user of that tenant here: the group lives in Keycloak, the
 * membership is the local row. A token that fails any of these is rejected at authentication time
 * (see [SolidblocksJwtAuthenticationConverter]).
 *
 * Group membership is carried as full paths, such as "/acme" and "/acme/env1", and the first
 * segment is the tenant. All groups have to share it, or the membership is ambiguous and access is
 * denied (see [tenantNameFromGroups]).
 *
 * [tenant] is the resolved id; [tenantName] is the readable name, used for permission scoping and
 * display.
 */
data class SolidblocksJwtPrincipal(
    val subject: String,
    val email: String,
    val groups: List<String>,
    val tenant: TenantId,
    val tenantName: TenantName,
) : SolidblocksPrincipal {
    init {
        require(subject.isNotBlank()) { "principal subject must not be blank" }
        require(email.isNotBlank()) { "principal email must not be blank" }
        require(groups.isNotEmpty()) { "principal must belong to at least one group" }
    }

    fun permissions(): ResourcePermissions = ResourcePermissions.tenantPermissions(tenantName)

    companion object {
        /**
         * The tenant name shared by every group path: "/acme" and "/acme/env1" both give "acme".
         * Throws when the groups are empty or share no first segment, so an ambiguous token is
         * denied access.
         */
        fun tenantNameFromGroups(groups: List<String>): TenantName {
            val firstLevels =
                groups
                    .map { path -> path.split("/").filter(String::isNotEmpty).firstOrNull() }
                    .toSet()

            check(firstLevels.size == 1 && firstLevels.first() != null) {
                "ambiguous group membership: all groups must share the same tenant, but found $groups"
            }

            return TenantName(firstLevels.first()!!)
        }
    }
}
