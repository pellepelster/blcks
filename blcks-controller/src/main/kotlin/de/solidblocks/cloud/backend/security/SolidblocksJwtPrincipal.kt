package de.solidblocks.cloud.backend.security

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions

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
