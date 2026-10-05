package de.solidblocks.cloud.backend.s3

import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.BlobPath
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component

@Component
class TenantStorageManager(
    private val storage: BinaryStorage,
) : TenantDeletionStep {
    private val logger = KotlinLogging.logger {}

    override val what = "stored data"

    override val stage = TenantDeletionStages.TENANT_STORAGE

    override fun requestDeletion(tenant: TenantDeletionTarget): Int {
        val directory = BlobPath(tenant.resourceId)
        val found = storage.list(directory).size
        if (found == 0) {
            return 0
        }

        storage.deleteTree(directory)
        return found
    }

    override fun isDeleted(tenant: TenantDeletionTarget): Boolean {
        val remaining = storage.list(BlobPath(tenant.resourceId))
        if (remaining.isNotEmpty()) {
            logger.warn { "${remaining.size} blob(s) of tenant '${tenant.resourceId.id}' could not be deleted" }
            return false
        }
        return true
    }
}
