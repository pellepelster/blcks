package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions

/**
 * The authenticated caller, derived from the validated JWT and resolved against the
 * tenant and user stores. [subject] and [email] are mandatory and the caller must belong
 * to at least one [groups] entry whose common first path segment names an existing tenant,
 * and [subject] must be a user of that same tenant here - the group lives in Keycloak, the
 * membership is the local row. A token lacking any of these - naming an unknown tenant, or
 * a tenant its user does not belong to - is rejected at authentication time (see
 * [SolidblocksJwtAuthenticationConverter]).
 *
 * Group membership is carried as full paths (e.g. "/acme", "/acme/env1"); the first
 * path segment is the caller's tenant. All groups must share the same first segment,
 * otherwise the membership is ambiguous and access is denied (see [tenantNameFromGroups]).
 *
 * [tenant] is the resolved id; [tenantName] is the human-readable name (used for
 * permission scoping and display).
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

    /** The caller's permissions: scoped to their tenant. */
    fun permissions(): ResourcePermissions = ResourcePermissions.tenantPermissions(tenantName)

    companion object {
        /**
         * The tenant name shared by every group path ("/acme" and "/acme/env1" both
         * yield "acme"). Throws when the groups are empty or do not all share the same
         * first segment, so an ambiguous token is denied access.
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
