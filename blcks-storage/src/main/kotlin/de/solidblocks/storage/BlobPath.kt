package de.solidblocks.storage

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

/**
 * Tenant scoped address of a blob in a [BinaryStorage]: the owning tenant, then the chain of
 * resources the blob belongs to, then free path segments. Renders to
 * `tenants/<tenant>/[services/<id>|deployments/<id>|…]/<segments…>`, so tenant separation is
 * built into the type - a path outside a tenant's directory cannot be expressed.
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
        get() = listOf(TENANTS_DIRECTORY, tenant.id) + resources.flatMap { listOf(it.storageDirectory(), it.id) } + segments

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
        const val TENANTS_DIRECTORY = "tenants"

        /**
         * Where a [BinaryStorage] stages a write before moving it into place - below
         * `tenants/`, so the move stays inside whatever filesystem the tenant data sits on.
         * No tenant may claim the name, so a staged file is never addressable as a blob.
         */
        const val STAGING_DIRECTORY = ".tmp"

        private val NUL: Char = Char(0)

        private fun EntityResourceId.storageDirectory() =
            when (this) {
                is ServiceResourceId -> "services"
                is DeploymentResourceId -> "deployments"
                is ServerResourceId -> "servers"
                is EnvironmentResourceId -> "environments"
                is ResourceGroupResourceId -> "resource-groups"
                is UserResourceId -> "users"
                is DomainResourceId -> "domains"
                is TakeoutResourceId -> "takeouts"
                else -> throw IllegalArgumentException("no storage directory defined for ${this::class.simpleName}")
            }

        // Segments may carry anything an S3 key may carry, minus what would change the
        // meaning of the rendered path or the filesystem path it maps to.
        fun requireValidSegment(segment: String) =
            require(
                segment.isNotEmpty() &&
                    segment != "." &&
                    segment != ".." &&
                    !segment.contains('/') &&
                    !segment.contains(NUL),
            ) {
                "invalid blob path segment '$segment'"
            }
    }
}
