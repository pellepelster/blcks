package de.solidblocks.cloud.backend.cache

import de.solidblocks.base.SolidblocksCachesConfiguration
import de.solidblocks.base.SolidblocksCachesConfiguration.CacheSpec
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.cache.caffeine.CaffeineCache
import org.springframework.cache.support.SimpleCacheManager
import java.time.Duration

class CacheConfigurationTest {
    @Test
    fun `builds every declared cache`() {
        manager(SolidblocksCachesConfiguration()).cacheNames.toSet() shouldBe CacheConfiguration.DEFAULTS.keys
    }

    @Test
    fun `keeps the default of a cache the configuration says nothing about`() {
        val cache = caffeineCache(SolidblocksCachesConfiguration(), CacheConfiguration.POSTGRESQL_BACKUPS)

        cache.lifetime() shouldBe CacheConfiguration.DEFAULTS[CacheConfiguration.POSTGRESQL_BACKUPS]!!.ttl
    }

    @Test
    fun `uses the configured lifetime and size instead of the default`() {
        val configured =
            SolidblocksCachesConfiguration(
                mapOf(
                    CacheConfiguration.POSTGRESQL_BACKUPS to
                        CacheSpec(Duration.ofMinutes(30), maximumSize = 7),
                ),
            )

        val cache = caffeineCache(configured, CacheConfiguration.POSTGRESQL_BACKUPS)

        cache.lifetime() shouldBe Duration.ofMinutes(30)
        cache.maximumSize() shouldBe 7
    }

    @Test
    fun `refuses a name that is no cache of this application`() {
        val configured =
            SolidblocksCachesConfiguration(
                mapOf("postgres-backups" to CacheSpec(Duration.ofMinutes(5), maximumSize = 1)),
            )

        val exception = shouldThrow<IllegalArgumentException> { manager(configured) }

        exception.message!! shouldContain "postgres-backups"
    }

    @Test
    fun `refuses a lifetime or a size that keeps nothing`() {
        shouldThrow<IllegalArgumentException> { CacheSpec(Duration.ZERO, maximumSize = 1) }
        shouldThrow<IllegalArgumentException> { CacheSpec(Duration.ofMinutes(1), maximumSize = 0) }
    }

    private fun manager(caches: SolidblocksCachesConfiguration): SimpleCacheManager =
        CacheConfiguration(caches).cacheManager().apply { afterPropertiesSet() }

    private fun caffeineCache(
        caches: SolidblocksCachesConfiguration,
        name: String,
    ) = manager(caches).getCache(name) as CaffeineCache

    private fun CaffeineCache.lifetime() =
        nativeCache
            .policy()
            .expireAfterWrite()
            .get()
            .expiresAfter

    private fun CaffeineCache.maximumSize() =
        nativeCache
            .policy()
            .eviction()
            .get()
            .maximum
}
