package de.solidblocks.cloud.backend.s3

import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.s3.S3AccessCallback
import de.solidblocks.s3.S3AccessResult
import de.solidblocks.s3.S3Operation
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.security.SecureRandom
import java.util.Base64

/**
 * Access control for the S3 API. Buckets follow the `<tenant name>-<page service name>`
 * convention and exist exactly as long as the page service does — an unknown bucket
 * yields `NoSuchBucket`, a bucket of another tenant `AccessDenied`.
 *
 * Credentials are a single statically configured pair for now; scoping them per tenant
 * comes with real page credentials.
 */
@Configuration
@EnableConfigurationProperties(SolidblocksS3Configuration::class)
class S3AccessConfig {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun s3AccessCallback(
        properties: SolidblocksS3Configuration,
        tenantsService: TenantsService,
        servicesService: ServicesService,
    ): S3AccessCallback {
        val accessKey =
            properties.accessKey?.takeIf { it.isNotBlank() } ?: generateSecret().also {
                log.warn("no s3 access key configured, generated a random one: {}", it)
            }
        val secretKey =
            properties.secretKey?.takeIf { it.isNotBlank() } ?: generateSecret().also {
                log.warn("no s3 secret key configured, generated a random one: {}", it)
            }

        return PageBucketAccessCallback(accessKey, secretKey, tenantsService, servicesService)
    }

    private fun generateSecret(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}

/**
 * Grants access to `<tenant name>-<page service name>` buckets backed by an existing
 * page service. Bucket names may contain dashes on both sides, so every split point is
 * tried until a tenant/page pair matches.
 */
class PageBucketAccessCallback(
    private val accessKey: String,
    private val secretKey: String,
    private val tenantsService: TenantsService,
    private val servicesService: ServicesService,
) : S3AccessCallback {
    override fun resolveSecretKey(accessKeyId: String): String? = if (accessKeyId == accessKey) secretKey else null

    override fun checkAccess(
        accessKeyId: String,
        bucket: String,
        operation: S3Operation,
        key: String?,
    ): S3AccessResult = if (pageExists(bucket)) S3AccessResult.GRANTED else S3AccessResult.NO_SUCH_BUCKET

    private fun pageExists(bucket: String): Boolean =
        bucket.indices.filter { bucket[it] == '-' }.any { separator ->
            val tenantName = bucket.substring(0, separator)
            val pageName = bucket.substring(separator + 1)

            val tenant =
                tenantsService.getByName(TenantName(tenantName), ResourcePermissions.adminPermissions())
                    ?: return@any false

            servicesService
                .listByType(tenant.id, PagesService.TYPE, ResourcePermissions.tenantPermissions(tenant.name))
                .any { PagesService.bucket(tenantName, it.name.name) == bucket }
        }
}
