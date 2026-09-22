package de.solidblocks.cloud.backend.cache

import com.github.benmanes.caffeine.cache.Caffeine
import de.solidblocks.base.SolidblocksCachesConfiguration
import de.solidblocks.base.SolidblocksCachesConfiguration.CacheSpec
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.caffeine.CaffeineCache
import org.springframework.cache.support.SimpleCacheManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

/**
 * The controller's local caches, built with Caffeine: one process holds them, a restart loses them,
 * and nothing outside the jvm reads them.
 *
 * Every cache is declared here, not at the call site, with what `@Cacheable("...")` does not show:
 * how long an entry is worth answering with, and how many are kept. A name not declared here is a
 * typo rather than a cache with unstated behaviour, thus [SimpleCacheManager] and not
 * `CaffeineCacheManager`.
 *
 * The numbers below are the defaults, and the reasoning for each is beside it. An installation
 * that wants another one sets `solidblocks.caches.<name>` (see [SolidblocksCachesConfiguration]);
 * a name it does not recognise fails the start rather than being ignored.
 */
@Configuration
@EnableCaching
@EnableConfigurationProperties(SolidblocksCachesConfiguration::class)
class CacheConfiguration(
    private val caches: SolidblocksCachesConfiguration = SolidblocksCachesConfiguration(),
) {
    @Bean
    fun cacheManager(): SimpleCacheManager {
        caches.requireKnown(DEFAULTS.keys)

        return SimpleCacheManager().apply {
            setCaches(DEFAULTS.map { (name, default) -> cache(name, caches.specFor(name, default)) })
        }
    }

    private fun cache(
        name: String,
        spec: CacheSpec,
    ) = CaffeineCache(
        name,
        Caffeine
            .newBuilder()
            .expireAfterWrite(spec.ttl)
            .maximumSize(spec.maximumSize)
            .build(),
    )

    companion object {
        /** What `pgbackrest info` last said about one deployment's repository. */
        const val POSTGRESQL_BACKUPS = "postgresql-backups"

        /** The packages read out of one stored syft report, keyed by the report's id. */
        const val SBOM_SNAPSHOTS = "sbom-snapshots"

        /** Which machines a deployment runs on, keyed by the deployment and the server. */
        const val DEPLOYMENT_INSTANCES = "deployment-instances"

        /** The page and environment a bucket name stands for, keyed by the bucket name. */
        const val PAGE_BUCKETS = "page-buckets"

        /** The tenant a token acts in, keyed by its subject and the tenant its groups name. */
        const val PRINCIPAL_TENANTS = "principal-tenants"

        /**
         * Every cache this application has, with the lifetime and the size it keeps unless an
         * installation says otherwise. The keys are also what a configured name is checked against.
         */
        val DEFAULTS: Map<String, CacheSpec> =
            mapOf(
                // Reading it is an ssh session to the machine, so a page that shows it must
                // not open one per render. Five minutes, because the whole repository is read
                // at once and every page of the list is then served from this entry: a daily
                // full backup with hourly incrementals leaves hundreds of them in a window.
                // A backup taken now therefore takes up to five minutes to show, which is why
                // the tab has a refresh; see `PgbackrestInfo.forget`.
                POSTGRESQL_BACKUPS to CacheSpec(Duration.ofMinutes(5), maximumSize = 1_000),
                // The packages of one stored SBOM, a document of megabytes read again for
                // every keystroke in the search box. A report never changes, so the lifetime
                // only gives the heap back, and the size is small because one entry holds
                // every package of a server.
                SBOM_SNAPSHOTS to CacheSpec(Duration.ofMinutes(10), maximumSize = 64),
                // Whether a deployment runs on the server that reports an ansible event, asked
                // once for every task of a run. Ten minutes answers most runs out of one
                // lookup, and bounds how long an entry outlives the rows it was read from: a
                // purged tenant takes its deployments with it. Only a membership that holds is
                // kept (see `DeploymentInstanceCache`), so an entry is a pair of ids and a
                // true, and the estate decides how many there are.
                DEPLOYMENT_INSTANCES to CacheSpec(Duration.ofMinutes(10), maximumSize = 10_000),
                // The page a bucket name stands for, asked three times by every S3 request and
                // answered from the database with a tenant lookup and two listings per dash in
                // the name. Only a name that stands for one page is kept (see
                // `PageBucketResolver`), the names never change, and the delete of a page drops
                // the entries, so the lifetime only bounds how long an entry outlives the purge
                // of a tenant, whose keys are gone by then. There is one entry per page and
                // environment it was published to.
                PAGE_BUCKETS to CacheSpec(Duration.ofMinutes(5), maximumSize = 10_000),
                // The tenant a token acts in, resolved from two rows for every authenticated
                // request. Five minutes bounds how long an answer outlives the rows it was
                // read from; the wipe of a tenant, which is the only thing that removes them,
                // drops the entries itself (see `PrincipalTenantCache`). There is one entry
                // per signed-in user, and only a resolution that holds is kept.
                PRINCIPAL_TENANTS to CacheSpec(Duration.ofMinutes(5), maximumSize = 10_000),
            )
    }
}
