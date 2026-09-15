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

/**
 * The page a bucket name stands for, answered out of memory.
 *
 * Every S3 request asks three times - the signature check, the access check, and the storage
 * placing the bucket on disk - and a bucket is `<tenant>-<environment>-<page>` whose three names
 * may all hold a dash, so one answer from the database is a tenant lookup and two listings per
 * dash. Asked each time, a page publishing hundreds of files costs tens of thousands of reads for
 * the one answer.
 *
 * Only a bucket that stands for one page is kept. A name that stands for none, or for more than
 * one, is asked again: the page created next makes it stand for something, and a kept nothing
 * would answer its first publish with `NoSuchBucket`. A tenant, an environment and a page keep
 * their names, so a kept answer goes stale only when the page is deleted, which drops the entries
 * (see [forget]). [CacheConfiguration.PAGE_BUCKETS] bounds how long an entry outlives the purge of
 * a tenant, which takes the rows without passing here; the page's keys are read live on every
 * request, so an entry that outlives its page grants nothing.
 *
 * Its own bean rather than a method of [PagesService], because Spring's cache runs in a proxy and
 * a call a bean makes to itself does not pass one.
 */
@Component
class PageBucketResolver(
    // lazy: the service layer holds the pages manager, which holds this resolver
    @Lazy private val serviceService: ServiceService,
    private val environmentService: EnvironmentService,
    private val tenantService: TenantService,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * The page and environment [bucket] belongs to. Null when no page claims the name, and null
     * when more than one does: nothing says which owns it, so neither is answered.
     */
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

    /**
     * Every page that renders [bucket], read from the database each time. A bucket is
     * `<tenant>-<environment>-<page>` and all three names may hold a dash, so the split cannot be
     * read off the string. Every dash is tried as the end of the tenant name, and what follows is
     * matched against that tenant's environments and pages rather than split again.
     */
    fun claimants(bucket: String): List<PageBucket> =
        bucket.indices
            .filter { bucket[it] == '-' }
            .flatMap { separator ->
                pagesForBucket(bucket.substring(0, separator), bucket.substring(separator + 1))
            }

    /** Drops every kept answer. Called once the delete of a page is committed. */
    @CacheEvict(CacheConfiguration.PAGE_BUCKETS, allEntries = true)
    fun forget() {
        // the annotation does the work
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
