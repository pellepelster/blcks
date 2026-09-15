package de.solidblocks.cloud.backend.s3

import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.s3.S3AccessCallback
import de.solidblocks.s3.S3AccessResult
import de.solidblocks.s3.S3Operation
import org.springframework.stereotype.Component

/**
 * Access control for the S3 API. A bucket is named
 * `<tenant name>-<environment name>-<page service name>` and exists as long as the page service
 * does: an unknown bucket answers `NoSuchBucket`, another page's `AccessDenied`.
 *
 * Every page carries its own key pair per environment, minted by that environment's first
 * deployment, so a key signs requests for one bucket and a staging key cannot write over
 * production.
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
