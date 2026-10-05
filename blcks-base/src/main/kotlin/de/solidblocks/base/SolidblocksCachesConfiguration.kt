package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "solidblocks")
class SolidblocksCachesConfiguration(
    val caches: Map<String, CacheSpec> = emptyMap(),
) {
    data class CacheSpec(
        val ttl: Duration,
        val maximumSize: Long,
    ) {
        init {
            require(!ttl.isZero && !ttl.isNegative) { "ttl must be positive, was $ttl" }
            require(maximumSize > 0) { "maximum-size must be positive, was $maximumSize" }
        }
    }

    fun specFor(
        name: String,
        default: CacheSpec,
    ): CacheSpec = caches[name] ?: default

    fun requireKnown(known: Set<String>) {
        val unknown = caches.keys - known
        require(unknown.isEmpty()) {
            "solidblocks.caches names ${unknown.sorted()}, which are no caches of this application; known are ${known.sorted()}"
        }
    }
}
