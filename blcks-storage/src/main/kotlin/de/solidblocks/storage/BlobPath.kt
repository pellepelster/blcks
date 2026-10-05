package de.solidblocks.storage

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.TenantResourceId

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

        const val STAGING_DIRECTORY = ".tmp"

        fun requireValidSegment(segment: String) = StorageConstants.requireValidSegment(segment)
    }
}
