package de.solidblocks.cloud.backend.ratelimit

import com.github.benmanes.caffeine.cache.Caffeine
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

/**
 * A bucket per key that holds [RateLimit.capacity] attempts and refills evenly over
 * [RateLimit.window], held in one process and lost on a restart, like every other cache of this
 * application (see doc/architecture/CODE.md). The controller runs as a single node, so one process
 * is every request; a second node would give each its own buckets.
 *
 * A bucket is kept as the time it would be empty until rather than as a number of tokens, so the
 * arithmetic is whole nanoseconds and a refused caller is told the exact moment they are let in.
 *
 * Buckets are bounded twice, because the keys come from the outside: an untouched key is dropped
 * after [RateLimit.window], by which time it has refilled to full, and [maximumKeys] caps how many
 * are kept at once. Eviction under that cap forgets what a key spent, so the cap is far above the
 * number of clients an endpoint sees in a window.
 *
 * Keys are opaque: the caller hashes what it limits on (see [RateLimitKeys]), so no address
 * reaches this map.
 */
class RateLimiter(
    limit: RateLimit,
    maximumKeys: Long = DEFAULT_MAXIMUM_KEYS,
    /** Overridden by tests to move time without waiting for it. */
    private val nanoTime: () -> Long = System::nanoTime,
) {
    /** What one attempt costs, as the time it takes to refill. */
    private val interval = limit.window.toNanos() / limit.capacity

    /** How far ahead of now a bucket may be spent, which is what makes the capacity a burst. */
    private val burst = interval * (limit.capacity - 1)

    private val buckets =
        Caffeine
            .newBuilder()
            .expireAfterWrite(limit.window)
            .maximumSize(maximumKeys)
            .build<String, Long>()

    /**
     * Spends one attempt of [key], or refuses it. Atomic for each key: two requests that arrive
     * together spend two attempts, never the same one.
     */
    fun tryConsume(key: String): RateLimitDecision {
        val decision = AtomicReference<RateLimitDecision>()

        buckets.asMap().compute(key) { _, emptyUntil ->
            val now = nanoTime()
            // a bucket that ran empty in the past is as full as one that never was
            val spent = maxOf(emptyUntil ?: now, now)
            val ahead = spent - now

            if (ahead > burst) {
                decision.set(RateLimitDecision.Refused(Duration.ofNanos(ahead - burst)))
                spent
            } else {
                decision.set(RateLimitDecision.Allowed)
                spent + interval
            }
        }

        return decision.get()
    }

    companion object {
        /**
         * Enough for every client an endpoint of this application sees inside a window, and small
         * enough that the map cannot grow past a few megabytes. One entry is a hash and a number.
         */
        const val DEFAULT_MAXIMUM_KEYS = 100_000L
    }
}
