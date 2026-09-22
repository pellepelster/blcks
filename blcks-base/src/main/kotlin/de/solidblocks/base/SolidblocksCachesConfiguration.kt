package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * How long each of the controller's in-memory caches keeps an answer, and how many it keeps.
 *
 * One entry per cache, by the name the cache is declared under. A name that is not declared is
 * refused at startup rather than ignored: a misspelt key would otherwise leave the cache on its
 * default and say nothing, which is the failure mode this class exists to remove.
 *
 * A cache left out of the configuration keeps the default the code names for it. There is no
 * value that turns a cache off; a lifetime of zero would be one, and is refused, because a cache
 * that keeps nothing reads as a cache that is simply slow.
 */
@ConfigurationProperties(prefix = "solidblocks")
class SolidblocksCachesConfiguration(
    /** One entry per cache that is configured, by the name the cache is declared under. */
    val caches: Map<String, CacheSpec> = emptyMap(),
) {
    /**
     * The settings of one cache. Both values are checked here rather than where the cache is
     * built, so a bad one fails the context instead of the first read.
     */
    data class CacheSpec(
        val ttl: Duration,
        val maximumSize: Long,
    ) {
        init {
            require(!ttl.isZero && !ttl.isNegative) { "ttl must be positive, was $ttl" }
            require(maximumSize > 0) { "maximum-size must be positive, was $maximumSize" }
        }
    }

    /**
     * The settings of [name], or [default] when the configuration says nothing about it.
     */
    fun specFor(
        name: String,
        default: CacheSpec,
    ): CacheSpec = caches[name] ?: default

    /** Fails when the configuration names a cache that does not exist; see the class comment. */
    fun requireKnown(known: Set<String>) {
        val unknown = caches.keys - known
        require(unknown.isEmpty()) {
            "solidblocks.caches names ${unknown.sorted()}, which are no caches of this application; known are ${known.sorted()}"
        }
    }
}
