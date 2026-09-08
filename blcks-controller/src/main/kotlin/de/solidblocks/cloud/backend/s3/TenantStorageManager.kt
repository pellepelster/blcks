package de.solidblocks.cloud.backend.s3

import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.core.tenant.TenantDataManager
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.BlobPath
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component

/**
 * Cleanup of everything a tenant has stored - page data, takeout archives, uploaded artifacts. All
 * of it lives below the tenant's own directory (see [BlobPath]), so this is one delete.
 *
 * Here rather than with any of them, because it has to outlive their rows: after a purge nothing
 * resolves a bucket or a takeout, but the tenant's directory is still addressable by resource id.
 */
@Component
class TenantStorageManager(
    private val storage: BinaryStorage,
) : TenantDataManager {
    private val logger = KotlinLogging.logger {}

    override val system = "tenant storage"

    /**
     * Recursively deletes everything stored for a tenant, and is idempotent. Reports failure unless
     * the directory is empty afterwards, because the caller then drops the rows that could find
     * this data again.
     */
    override fun deleteTenantData(resourceId: TenantResourceId): Boolean {
        val tenant = BlobPath(resourceId)
        storage.deleteTree(tenant)

        val remaining = storage.list(tenant)
        if (remaining.isNotEmpty()) {
            logger.warn { "${remaining.size} blob(s) of tenant '${resourceId.id}' could not be deleted" }
            return false
        }
        return true
    }

    /** Nothing is stored under a tenant's name; everything is keyed by resource id. */
    override fun deleteTenantData(name: TenantName) = true
}
