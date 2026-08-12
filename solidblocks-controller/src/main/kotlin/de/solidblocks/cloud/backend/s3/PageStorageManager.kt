package de.solidblocks.cloud.backend.s3

import de.solidblocks.cloud.backend.tenant.TenantDataManager
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.s3.S3Properties
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path

/**
 * Owns the on-disk S3 storage tree (see PageBucketPathResolver for its layout).
 * Cleanup that outlives the database rows lives here: after a tenant purge the
 * bucket-to-path resolution is gone, but the tenant's directory is addressable by its
 * resource id alone.
 */
@Component
class PageStorageManager(
    private val s3Properties: S3Properties,
) : TenantDataManager {
    private val logger = KotlinLogging.logger {}

    override val system = "page storage"

    /**
     * Recursively deletes everything stored for a tenant; idempotent. Reports failure
     * unless the directory is gone afterwards — a partial delete must not be mistaken
     * for a finished one, because the caller then drops the rows that could find this
     * data again.
     */
    override fun deleteTenantData(resourceId: TenantResourceId): Boolean {
        val root = Path.of(s3Properties.dataDir).normalize()
        val tenantDir = root.resolve(ModelConstants.tenantDataDir(resourceId.id)).normalize()
        require(tenantDir.startsWith(root) && tenantDir != root) {
            "tenant data directory for '${resourceId.id}' escapes the storage root"
        }

        tenantDir.toFile().deleteRecursively()

        if (Files.exists(tenantDir)) {
            logger.warn { "tenant data directory '$tenantDir' could not be deleted" }
            return false
        }
        return true
    }

    /** Nothing is stored under a tenant's name; page data is keyed by resource id. */
    override fun deleteTenantData(name: TenantName) = true
}
