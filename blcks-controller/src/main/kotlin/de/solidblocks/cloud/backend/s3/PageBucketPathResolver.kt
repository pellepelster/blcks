package de.solidblocks.cloud.backend.s3

import de.solidblocks.base.StorageConstants
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.s3.storage.S3BucketPathResolver
import de.solidblocks.storage.BlobPath
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

@Component
class PageBucketPathResolver(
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
