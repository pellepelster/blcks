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

/** Locally attached storage, or storage attached over the network - see doc/architecture/STORAGE.md. */
enum class StorageType(
    val directory: String,
) {
    LOCAL("local"),
    VOLUME("volume"),
}

/**
 * The vocabulary the storage layout is spelled in: the directory names, and the one renderer
 * of a tenant scoped path. It lives here because the blob store and `ModelConstants` both have
 * to name the same directories, and two implementations of one layout can disagree - which puts
 * a reader at a path the writer never wrote to.
 *
 * The two storage roots are rendered here as well, because an ansible role has to be given the
 * root it prepares and cannot reach `ModelConstants`. Everything below a root is assembled in
 * `ModelConstants` alone; this object only names the parts those paths are assembled from.
 */
object StorageConstants {
    /** Mount point of every storage type: `/storage/<type>`. */
    const val STORAGE_ROOT = "/storage"

    /** Mount point of one storage type: `/storage/<type>`. Nothing is stored at [STORAGE_ROOT] itself. */
    fun storageRoot(type: StorageType) = "$STORAGE_ROOT/${type.directory}"

    /** Live data below a storage root - what a service reads and writes while it runs. */
    const val DATA_DIRECTORY = "data"

    /** Backup repositories below a storage root - what a restore reads. */
    const val BACKUP_DIRECTORY = "backup"

    /** Root of the tenant tree, below a data or backup root. */
    const val TENANTS_DIRECTORY = "tenants"

    /** A service's S3 storage, below the service's own directory. */
    const val SERVICE_S3_DIRECTORY = "s3"

    /** A bucket's object data, below [SERVICE_S3_DIRECTORY]. This is what the web server serves. */
    const val S3_DATA_DIRECTORY = "data"

    /** A bucket's object metadata, a sibling of [S3_DATA_DIRECTORY] and never served. */
    const val S3_META_DIRECTORY = "meta"

    /** In-flight multipart uploads, a sibling of [S3_DATA_DIRECTORY] and never served. */
    const val S3_UPLOADS_DIRECTORY = "uploads"

    /**
     * An entity's uploaded artifacts, below its own directory - deliberately outside
     * [SERVICE_S3_DIRECTORY], so nothing here is ever served without going through the
     * authenticated API.
     */
    const val ARTIFACTS_DIRECTORY = "artifacts"

    /** A tenant's takeout archives, likewise outside the tree the web server is rooted at. */
    const val TAKEOUTS_DIRECTORY = "takeouts"

    /** Vector's checkpoints - where it got to in the files and journals it ships. */
    const val VECTOR_DIRECTORY = "vector"

    /** A PostgreSQL cluster's data directory. */
    const val POSTGRESQL_DIRECTORY = "postgresql"

    /** A pgBackRest repository. A repository is a backup, so it hangs off [BACKUP_DIRECTORY]. */
    const val PGBACKREST_DIRECTORY = "pgbackrest"

    /** The ingress caddy's certificates, pushed configuration and access logs. */
    const val CADDY_DIRECTORY = "caddy"

    /** The environment's log store. */
    const val VICTORIALOGS_DIRECTORY = "victorialogs"

    /**
     * The platform's own static files, which the ingress caddy serves at
     * `static.<root domain>`. Belongs to no tenant, and is filled by the
     * `blcks_static` ansible role rather than by a running service.
     */
    const val STATIC_DIRECTORY = "static"

    private val NUL: Char = Char(0)

    /**
     * The kind segment an entity contributes, always plural: an entity is `<kind>/<resource id>`,
     * outermost owner first. A kind missing here is a kind nothing may be stored under yet.
     */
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

    /**
     * A tenant scoped path as its segments: the tenant, then a `<kind>/<resource id>` pair per
     * owning entity, then whatever hangs below. The single rendering of the tenant tree - the
     * blob store addresses files with it, and a machine path is this below a storage root.
     */
    fun tenantPath(
        tenant: TenantResourceId,
        resources: List<EntityResourceId> = emptyList(),
        segments: List<String> = emptyList(),
    ): List<String> =
        listOf(TENANTS_DIRECTORY, tenant.id) +
            resources.flatMap { listOf(storageDirectory(it), it.id) } +
            segments

    // Segments may carry anything an S3 key may carry, minus what would change the meaning of
    // the rendered path or the filesystem path it maps to.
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
