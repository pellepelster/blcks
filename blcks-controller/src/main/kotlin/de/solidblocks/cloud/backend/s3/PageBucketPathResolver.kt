package de.solidblocks.cloud.backend.s3

import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.s3.storage.S3BucketPathResolver
import de.solidblocks.storage.BlobPath
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

/**
 * Places every bucket below `tenants/<tenant resource id>/services/<service resource
 * id>/s3-data` instead of a flat layout. The bucket name on the wire stays
 * `<tenant name>-<page service name>`; only the on-disk location is id-based, so it
 * survives renames and groups all of a tenant's data under one directory (which is
 * what the tenant wipe deletes, see TenantStorageManager).
 */
@Component
class PageBucketPathResolver(
    // lazy: the storage backend pulls this resolver, and PagesService reaches back
    // into the service layer
    @Lazy private val pagesService: PagesService,
) : S3BucketPathResolver {
    override fun resolve(bucket: String): BlobPath? =
        pagesService.pageForBucket(bucket)?.let {
            BlobPath(
                it.resourceGroup.tenant.resourceId,
                listOf(it.resourceId),
                listOf(ModelConstants.SERVICE_S3_DATA_DIRECTORY),
            )
        }
}
