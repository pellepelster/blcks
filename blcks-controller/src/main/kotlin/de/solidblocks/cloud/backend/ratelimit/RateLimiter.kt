package de.solidblocks.cloud.backend.ratelimit

import com.github.benmanes.caffeine.cache.Caffeine
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

/**
 * A bucket for each key that holds [RateLimit.capacity] attempts and refills evenly over
 * [RateLimit.window], held in one process and lost on a restart - the same terms every other cache
 * of this application has (see doc/architecture/CODE.md). The controller runs as a single node, so
 * one process is every request; a second node would give each its own buckets, and so a caller as
 * many attempts as there are nodes.
 *
 * A bucket is kept as the time it would be empty until rather than as a number of tokens: the
 * arithmetic is then whole nanoseconds instead of a fraction that has to be rounded, and the
 * moment a refused caller is told to come back at is the exact moment they are let in.
 *
 * Buckets are bounded twice, because the keys come from the outside and a map of them is itself a
 * way to fill the heap: an untouched key is dropped after [RateLimit.window] (by then it has
 * refilled to full, so dropping it and making it again are the same thing), and [maximumKeys] caps
 * how many are kept at once. Eviction under that cap forgets what a key has spent, which is why
 * the cap is far above the number of clients an endpoint sees in a window.
 *
 * Keys are opaque; the caller hashes what it is limiting on (see [RateLimitKeys]), so no address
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
