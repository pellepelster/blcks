package de.solidblocks.cloud.backend.cache

import com.github.benmanes.caffeine.cache.Caffeine
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.caffeine.CaffeineCache
import org.springframework.cache.support.SimpleCacheManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

/**
 * The controller's local caches, built with Caffeine: one process holds them, a restart loses them,
 * and nothing outside the jvm reads them (see doc/architecture/CODE.md).
 *
 * Every cache is declared here rather than at the call site, with what a reader of
 * `@Cacheable("...")` cannot see there: how long an entry is worth answering with, and how many are
 * kept. A name not declared here is a typo rather than a cache with unstated behaviour, which is
 * why [SimpleCacheManager] is used and not `CaffeineCacheManager`.
 */
@Configuration
@EnableCaching
class CacheConfiguration {
    @Bean
    fun cacheManager(): SimpleCacheManager =
        SimpleCacheManager().apply {
            setCaches(
                listOf(
                    // Reading it is an ssh session to the machine, so a page that shows it must
                    // not open one per render. A minute is short enough that a backup taken now
                    // shows up while a reader is still looking, and long enough that the tab of a
                    // service running in several environments costs one session per machine.
                    cache(POSTGRESQL_BACKUPS, Duration.ofSeconds(60), maximumSize = 1_000),
                    // The packages of one stored SBOM, a document of megabytes read again for
                    // every keystroke in the search box. A report never changes, so the lifetime
                    // only gives the heap back, and the size is small because one entry holds
                    // every package of a server.
                    cache(SBOM_SNAPSHOTS, Duration.ofMinutes(10), maximumSize = 64),
                    // Whether a deployment runs on the server that reports an ansible event, asked
                    // once for every task of a run. Ten minutes answers most runs out of one
                    // lookup, and bounds how long an entry outlives the rows it was read from: a
                    // purged tenant takes its deployments with it. Only a membership that holds is
                    // kept (see `DeploymentInstanceCache`), so an entry is a pair of ids and a
                    // true, and the estate decides how many there are.
                    cache(DEPLOYMENT_INSTANCES, Duration.ofMinutes(10), maximumSize = 10_000),
                    // The page a bucket name stands for, asked three times by every S3 request and
                    // answered from the database with a tenant lookup and two listings per dash in
                    // the name. Only a name that stands for one page is kept (see
                    // `PageBucketResolver`), the names never change, and the delete of a page drops
                    // the entries, so the lifetime only bounds how long an entry outlives the purge
                    // of a tenant, whose keys are gone by then. There is one entry per page and
                    // environment it was published to.
                    cache(PAGE_BUCKETS, Duration.ofMinutes(5), maximumSize = 10_000),
                    // The tenant a token acts in, resolved from two rows for every authenticated
                    // request. Five minutes bounds how long an answer outlives the rows it was
                    // read from; the wipe of a tenant, which is the only thing that removes them,
                    // drops the entries itself (see `PrincipalTenantCache`). There is one entry
                    // per signed-in user, and only a resolution that holds is kept.
                    cache(PRINCIPAL_TENANTS, Duration.ofMinutes(5), maximumSize = 10_000),
                ),
            )
        }

    private fun cache(
        name: String,
        expireAfterWrite: Duration,
        maximumSize: Long,
    ) = CaffeineCache(
        name,
        Caffeine
            .newBuilder()
            .expireAfterWrite(expireAfterWrite)
            .maximumSize(maximumSize)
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
    }
}
