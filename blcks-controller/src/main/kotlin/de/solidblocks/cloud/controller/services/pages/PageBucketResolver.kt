package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.model.PageBucket
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.resources.ResourcePermissions
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

@Component
class PageBucketResolver(
    @Lazy private val serviceService: ServiceService,
    private val environmentService: EnvironmentService,
    private val tenantService: TenantService,
) {
    private val logger = KotlinLogging.logger {}

    @Cacheable(CacheConfiguration.PAGE_BUCKETS, key = "#bucket", unless = "#result == null")
    fun resolve(bucket: String): PageBucket? {
        val claimants = claimants(bucket)

        if (claimants.size > 1) {
            logger.warn {
                "bucket '$bucket' is claimed by ${claimants.size} pages " +
                    "(${claimants.joinToString { it.service.resourceId.id }}), refusing to resolve it"
            }
            return null
        }

        return claimants.singleOrNull()
    }

    fun claimants(bucket: String): List<PageBucket> =
        bucket.indices
            .filter { bucket[it] == '-' }
            .flatMap { separator ->
                pagesForBucket(bucket.substring(0, separator), bucket.substring(separator + 1))
            }

    @CacheEvict(CacheConfiguration.PAGE_BUCKETS, allEntries = true)
    fun forget() {
    }

    private fun pagesForBucket(
        tenantName: String,
        rest: String,
    ): List<PageBucket> {
        val tenant =
            runCatching { TenantName(tenantName) }
                .getOrNull()
                ?.let { tenantService.getByName(it, ResourcePermissions.adminPermissions()) }
                ?: return emptyList()

        val permissions = ResourcePermissions.tenantPermissions(tenant.name)
        val pages = serviceService.listByType(tenant.id, PagesService.TYPE, permissions)

        return environmentService.list(tenant.id, permissions).flatMap { environment ->
            val prefix = "${environment.name.name}-"
            if (!rest.startsWith(prefix)) {
                return@flatMap emptyList()
            }
            val pageName = rest.removePrefix(prefix)
            pages.filter { it.name.name == pageName }.map { PageBucket(it, environment) }
        }
    }
}
