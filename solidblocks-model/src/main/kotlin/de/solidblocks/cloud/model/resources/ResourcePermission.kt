package de.solidblocks.cloud.model.resources

import de.solidblocks.cloud.model.entities.TenantName

fun List<String>.parsePermissions() = ResourcePermissions(this.map { ResourcePermission.parse(it) })

fun String.parsePermissions() = listOf(this).parsePermissions()

data class ResourceGroupPermission(
    val wildcard: Boolean,
    val resourceGroup: String?,
)

data class EnvironmentPermission(
    val wildcard: Boolean,
    val environment: String?,
)

data class TenantPermission(
    val wildcard: Boolean,
    val tenant: String?,
)

data class ResourcePermissions(
    val permissions: List<ResourcePermission> = emptyList(),
) {
    val isResourceGroupWildcard: Boolean
        get() = permissions.any { it.resourceGroup.wildcard }

    val resourceGroups: List<String>
        get() = permissions.mapNotNull { it.resourceGroup.resourceGroup }

    val isEnvironmentWildcard: Boolean
        get() = permissions.any { it.environment.wildcard }

    val environments: List<String>
        get() = permissions.mapNotNull { it.environment.environment }

    val isTenantWildcard: Boolean
        get() = permissions.any { it.tenant.wildcard }

    val tenants: List<String>
        get() = permissions.mapNotNull { it.tenant.tenant }

    companion object {
        fun parse(permissions: List<String>) = ResourcePermissions(permissions.map { ResourcePermission.parse(it) })

        fun adminPermissions() = listOf("srn:*:*:*").parsePermissions()

        fun tenantPermissions(tenant: TenantName) = listOf("srn:${tenant.name}:*:*").parsePermissions()
    }
}

data class ResourcePermission(
    val tenant: TenantPermission,
    val resourceGroup: ResourceGroupPermission,
    val environment: EnvironmentPermission,
) {
    companion object {
        const val WILDCARD_CHAR = "*"

        fun parse(permission: String?): ResourcePermission {
            if (permission == null) {
                throw RuntimeException("invalid permissions syntax")
            }

            val parts = permission.split(":")

            if (parts.size != 4) {
                throw RuntimeException("invalid permissions syntax")
            }

            if (parts[0] != "srn") {
                throw RuntimeException("invalid permissions syntax")
            }

            if (parts[1].isBlank() || parts[2].isBlank() || parts[3].isBlank()) {
                throw RuntimeException("invalid permissions syntax")
            }

            val tenant =
                TenantPermission(
                    wildcard = parts[1] == WILDCARD_CHAR,
                    tenant = if (parts[1] == WILDCARD_CHAR) null else parts[1],
                )

            val resourceGroup =
                ResourceGroupPermission(
                    wildcard = parts[2] == WILDCARD_CHAR,
                    resourceGroup = if (parts[2] == WILDCARD_CHAR) null else parts[2],
                )

            val environment =
                EnvironmentPermission(
                    wildcard = parts[3] == WILDCARD_CHAR,
                    environment = if (parts[3] == WILDCARD_CHAR) null else parts[3],
                )

            // Resource groups and environments are children of a tenant and their names are only
            // unique within that tenant. A wildcard tenant combined with a concrete child would
            // therefore match that child name across every tenant, so it is rejected: a concrete
            // child requires a concrete tenant.
            if (tenant.wildcard && (!resourceGroup.wildcard || !environment.wildcard)) {
                throw RuntimeException(
                    "invalid permission '$permission': a wildcard tenant cannot be combined with a concrete resource group or environment",
                )
            }

            return ResourcePermission(tenant, resourceGroup, environment)
        }
    }
}
