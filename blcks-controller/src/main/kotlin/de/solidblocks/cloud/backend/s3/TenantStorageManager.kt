package de.solidblocks.cloud.backend.s3

import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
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
) : TenantDeletionStep {
    private val logger = KotlinLogging.logger {}

    override val what = "stored data"

    override val stage = TenantDeletionStages.TENANT_STORAGE

    /**
     * Recursively deletes everything stored for the tenant, and is idempotent. Answers how many
     * blobs it found, so a run that found none reports nothing to do rather than work.
     */
    override fun requestDeletion(tenant: TenantDeletionTarget): Int {
        val directory = BlobPath(tenant.resourceId)
        val found = storage.list(directory).size
        if (found == 0) {
            return 0
        }

        storage.deleteTree(directory)
        return found
    }

    /**
     * Whether the tenant's directory is empty. The delete goes no further while a blob is left,
     * because the next step drops the rows that could find this data again.
     */
    override fun isDeleted(tenant: TenantDeletionTarget): Boolean {
        val remaining = storage.list(BlobPath(tenant.resourceId))
        if (remaining.isNotEmpty()) {
            logger.warn { "${remaining.size} blob(s) of tenant '${tenant.resourceId.id}' could not be deleted" }
            return false
        }
        return true
    }
}
