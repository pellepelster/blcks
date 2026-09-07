package de.solidblocks.cloud.backend.s3

import de.solidblocks.base.StorageConstants
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.s3.storage.S3BucketPathResolver
import de.solidblocks.storage.BlobPath
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

/**
 * Places every bucket below `tenants/<tenant resource id>/environments/<environment resource
 * id>/services/<service resource id>/s3` rather than in a flat layout. The bucket name on the wire
 * is `<tenant name>-<environment name>-<page service name>`; only the on-disk location uses ids, so
 * it survives a rename and keeps a tenant's data under one directory, which the tenant wipe deletes.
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
                it.service.resourceGroup.tenant.resourceId,
                listOf(it.environment.resourceId, it.service.resourceId),
                listOf(StorageConstants.SERVICE_S3_DIRECTORY),
            )
        }
}
