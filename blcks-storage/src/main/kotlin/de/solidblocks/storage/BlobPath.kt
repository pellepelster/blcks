package de.solidblocks.storage

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.TenantResourceId

/**
 * Tenant scoped address of a blob in a [BinaryStorage]: the owning tenant, then the chain of
 * resources the blob belongs to, then free path segments. Renders to
 * `tenants/<tenant>/[services/<id>|deployments/<id>|…]/<segments…>`, so tenant separation is
 * built into the type - a path outside a tenant's directory cannot be expressed.
 *
 * The rendering is [StorageConstants.tenantPath], the same one a machine path is built from, so
 * a blob and the file a role writes for the same entities cannot end up under different names.
 */
class BlobPath(
    val tenant: TenantResourceId,
    val resources: List<EntityResourceId> = emptyList(),
    val segments: List<String> = emptyList(),
) {
    init {
        requireValidSegment(tenant.id)
        require(tenant.id != STAGING_DIRECTORY) { "'$STAGING_DIRECTORY' is reserved for staged writes, it cannot be a tenant" }
        resources.forEach {
            require(it !is TenantResourceId) { "a tenant is the scope of a blob path, not a resource inside it" }
            requireValidSegment(it.id)
        }
        segments.forEach { requireValidSegment(it) }
    }

    val components: List<String>
        get() = StorageConstants.tenantPath(tenant, resources, segments)

    fun resolve(vararg segments: String) = resolve(segments.toList())

    fun resolve(segments: List<String>) = BlobPath(tenant, resources, this.segments + segments)

    override fun toString() = components.joinToString("/")

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BlobPath) return false
        return components == other.components
    }

    override fun hashCode() = components.hashCode()

    companion object {
        const val TENANTS_DIRECTORY = StorageConstants.TENANTS_DIRECTORY

        /**
         * Where a [BinaryStorage] stages a write before moving it into place - below
         * `tenants/`, so the move stays inside whatever filesystem the tenant data sits on.
         * No tenant may claim the name, so a staged file is never addressable as a blob.
         */
        const val STAGING_DIRECTORY = ".tmp"

        fun requireValidSegment(segment: String) = StorageConstants.requireValidSegment(segment)
    }
}
