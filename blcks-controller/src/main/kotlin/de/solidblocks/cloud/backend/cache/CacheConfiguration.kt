package de.solidblocks.cloud.backend.cache

import com.github.benmanes.caffeine.cache.Caffeine
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.caffeine.CaffeineCache
import org.springframework.cache.support.SimpleCacheManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

/**
 * The controller's local caches. Caffeine is what a cache in this application is built with - one
 * process holds them, they are lost on a restart, and nothing outside the jvm reads them (see
 * doc/architecture/CODE.md).
 *
 * Every cache is declared here rather than by the code that uses it, with the one thing a reader
 * of `@Cacheable("...")` cannot see from the call site: how long an entry is worth answering with,
 * and how many of them are kept. A name that is not declared here is a typo rather than a cache
 * with unstated behaviour, which is why [SimpleCacheManager] is used and not the dynamic
 * `CaffeineCacheManager`.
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
    }
}
