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
        const val POSTGRESQL_BACKUPS = "postgresql-backups"

        const val SBOM_SNAPSHOTS = "sbom-snapshots"

        const val DEPLOYMENT_INSTANCES = "deployment-instances"

        const val PAGE_BUCKETS = "page-buckets"

        const val PRINCIPAL_TENANTS = "principal-tenants"

        val DEFAULTS: Map<String, CacheSpec> =
            mapOf(
                POSTGRESQL_BACKUPS to CacheSpec(Duration.ofMinutes(5), maximumSize = 1_000),
                SBOM_SNAPSHOTS to CacheSpec(Duration.ofMinutes(10), maximumSize = 64),
                DEPLOYMENT_INSTANCES to CacheSpec(Duration.ofMinutes(10), maximumSize = 10_000),
                PAGE_BUCKETS to CacheSpec(Duration.ofMinutes(5), maximumSize = 10_000),
                PRINCIPAL_TENANTS to CacheSpec(Duration.ofMinutes(5), maximumSize = 10_000),
            )
    }
}
