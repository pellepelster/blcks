package de.solidblocks.cloud.backend.s3

import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.s3.S3AccessCallback
import de.solidblocks.s3.S3AccessResult
import de.solidblocks.s3.S3Operation
import org.springframework.stereotype.Component

/**
 * Access control for the S3 API. Buckets follow the `<tenant name>-<page service name>`
 * convention and exist exactly as long as the page service does - an unknown bucket
 * yields `NoSuchBucket`, a bucket of another page `AccessDenied`.
 *
 * Every page carries its own credential pair per environment (minted by that environment's
 * first deployment), so a key only ever signs requests for the one bucket it publishes to -
 * a staging key cannot write over what production serves.
 */
@Component
class PageBucketAccessCallback(
    private val pagesService: PagesService,
) : S3AccessCallback {
    override fun resolveSecretKey(
        accessKeyId: String,
        bucket: String?,
    ): String? = bucket?.let { pagesService.resolveSecretKey(it, accessKeyId) }

    override fun checkAccess(
        accessKeyId: String,
        bucket: String,
        operation: S3Operation,
        key: String?,
    ): S3AccessResult {
        val page = pagesService.pageForBucket(bucket) ?: return S3AccessResult.NO_SUCH_BUCKET
        val credentials =
            pagesService.credentials(page.service.id, page.environment.id, adminPermissions())
                ?: return S3AccessResult.DENIED
        return if (credentials.accessKey == accessKeyId) S3AccessResult.GRANTED else S3AccessResult.DENIED
    }
}
