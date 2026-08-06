package de.solidblocks.cloud.model.resources

import de.solidblocks.cloud.model.entities.TenantName

fun List<String>.parsePermissions() = ResourcePermissions(this.map { ResourcePermission.parse(it) })

fun String.parsePermissions() = listOf(this).parsePermissions()

data class ServicePermission(
    val wildcard: Boolean,
    val service: String?,
)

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

data class NamePermission(
    val wildcard: Boolean,
    val name: String?,
)

data class ResourcePermissions(
    val permissions: List<ResourcePermission> = emptyList(),
) {
    companion object {
        fun parse(permissions: List<String>) = permissions.parsePermissions()

        fun adminPermissions() = ResourcePermission.srn().parsePermissions()

        fun tenantPermissions(tenant: TenantName) = ResourcePermission.srn(tenant = tenant.name).parsePermissions()
    }
}

data class ResourcePermission(
    val service: ServicePermission,
    val tenant: TenantPermission,
    val resourceGroup: ResourceGroupPermission,
    val environment: EnvironmentPermission,
    val name: NamePermission,
) {
    companion object {
        const val WILDCARD_CHAR = "*"

        /** Builds an srn permission string; omitted segments default to the wildcard. */
        fun srn(
            service: String = WILDCARD_CHAR,
            tenant: String = WILDCARD_CHAR,
            resourceGroup: String = WILDCARD_CHAR,
            environment: String = WILDCARD_CHAR,
            name: String = WILDCARD_CHAR,
        ) = "srn:$service:$tenant:$resourceGroup:$environment:$name"

        private fun <T> segment(
            part: String,
            create: (wildcard: Boolean, value: String?) -> T,
        ) = create(part == WILDCARD_CHAR, part.takeUnless { it == WILDCARD_CHAR })

        fun parse(permission: String?): ResourcePermission {
            if (permission == null) {
                throw RuntimeException("invalid permissions syntax")
            }

            val parts = permission.split(":")

            if (parts.size != 6) {
                throw RuntimeException("invalid permissions syntax")
            }

            if (parts[0] != "srn") {
                throw RuntimeException("invalid permissions syntax")
            }

            if (parts.drop(1).any { it.isBlank() }) {
                throw RuntimeException("invalid permissions syntax")
            }

            val service = segment(parts[1], ::ServicePermission)
            val tenant = segment(parts[2], ::TenantPermission)
            val resourceGroup = segment(parts[3], ::ResourceGroupPermission)
            val environment = segment(parts[4], ::EnvironmentPermission)
            val name = segment(parts[5], ::NamePermission)

            // Resource groups, environments and resource names are children of a tenant and are only
            // unique within that tenant. A wildcard tenant combined with a concrete child would
            // therefore match that child name across every tenant, so it is rejected: a concrete
            // child requires a concrete tenant. The service segment is an orthogonal namespace and
            // combines freely.
            if (tenant.wildcard && (!resourceGroup.wildcard || !environment.wildcard || !name.wildcard)) {
                throw RuntimeException(
                    "invalid permission '$permission': a wildcard tenant cannot be combined with a concrete resource group, environment or name",
                )
            }

            return ResourcePermission(service, tenant, resourceGroup, environment, name)
        }
    }
}
