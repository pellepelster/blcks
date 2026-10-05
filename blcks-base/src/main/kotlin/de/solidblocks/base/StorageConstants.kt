package de.solidblocks.base

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.DomainResourceId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TakeoutResourceId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.base.entities.UserResourceId

enum class StorageType(
    val directory: String,
) {
    LOCAL("local"),
    VOLUME("volume"),
}

object StorageConstants {
    const val STORAGE_ROOT = "/storage"

    fun storageRoot(type: StorageType) = "$STORAGE_ROOT/${type.directory}"

    const val DATA_DIRECTORY = "data"

    const val BACKUP_DIRECTORY = "backup"

    const val TENANTS_DIRECTORY = "tenants"

    const val SERVICE_S3_DIRECTORY = "s3"

    const val S3_DATA_DIRECTORY = "data"

    const val S3_META_DIRECTORY = "meta"

    const val S3_UPLOADS_DIRECTORY = "uploads"

    const val ARTIFACTS_DIRECTORY = "artifacts"

    const val TAKEOUTS_DIRECTORY = "takeouts"

    const val VECTOR_DIRECTORY = "vector"

    const val POSTGRESQL_DIRECTORY = "postgresql"

    const val PGBACKREST_DIRECTORY = "pgbackrest"

    const val CADDY_DIRECTORY = "caddy"

    const val VICTORIALOGS_DIRECTORY = "victorialogs"

    const val STATIC_DIRECTORY = "static"

    private val NUL: Char = Char(0)

    fun storageDirectory(resourceId: EntityResourceId): String =
        when (resourceId) {
            is ServiceResourceId -> "services"
            is DeploymentResourceId -> "deployments"
            is ServerResourceId -> "servers"
            is EnvironmentResourceId -> "environments"
            is ResourceGroupResourceId -> "resource-groups"
            is UserResourceId -> "users"
            is DomainResourceId -> "domains"
            is TakeoutResourceId -> "takeouts"
            else -> throw IllegalArgumentException("no storage directory defined for ${resourceId::class.simpleName}")
        }

    fun tenantPath(
        tenant: TenantResourceId,
        resources: List<EntityResourceId> = emptyList(),
        segments: List<String> = emptyList(),
    ): List<String> =
        listOf(TENANTS_DIRECTORY, tenant.id) +
            resources.flatMap { listOf(storageDirectory(it), it.id) } +
            segments

    fun requireValidSegment(segment: String) =
        require(
            segment.isNotEmpty() &&
                segment != "." &&
                segment != ".." &&
                !segment.contains('/') &&
                !segment.contains(NUL),
        ) {
            "invalid storage path segment '$segment'"
        }
}
