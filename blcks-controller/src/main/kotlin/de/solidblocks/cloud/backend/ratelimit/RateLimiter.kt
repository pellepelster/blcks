package de.solidblocks.cloud.backend.ratelimit

import com.github.benmanes.caffeine.cache.Caffeine
import de.solidblocks.base.ratelimit.RateLimit
import io.github.bucket4j.Bandwidth
import io.github.bucket4j.BucketConfiguration
import io.github.bucket4j.TimeMeter
import io.github.bucket4j.caffeine.Bucket4jCaffeine
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy
import io.github.bucket4j.distributed.proxy.ProxyManager
import java.time.Duration

/**
 * A bucket per key that holds [RateLimit.capacity] attempts and refills evenly over
 * [RateLimit.window]. The counting is Bucket4j's; this type is the shape the application asks a
 * limit in, and the one place that decides where the buckets are kept.
 *
 * The buckets are held in one process and lost on a restart, like every other cache of this
 * application (see doc/architecture/CODE.md). The controller runs as a single node, so one process
 * is every request; a second node would give each its own buckets. Bucket4j keeps the backend
 * behind [ProxyManager], so counting in PostgreSQL instead would replace the one assignment below
 * and nothing else (see doc/rate-limiting-backend.md).
 *
 * Buckets are bounded twice, because the keys come from the outside: [maximumKeys] caps how many
 * are kept at once, and a bucket is dropped as soon as it has refilled to full, at which point it
 * is indistinguishable from one that was never used. Eviction under the size cap forgets what a
 * key spent, so the cap is far above the number of clients an endpoint sees in a window.
 *
 * Keys are opaque: the caller hashes what it limits on (see [RateLimitKeys]), so no address
 * reaches this map. That also keeps PII out of whatever holds the buckets, which matters more if
 * they ever move to a table.
 */
class RateLimiter(
    limit: RateLimit,
    maximumKeys: Long = DEFAULT_MAXIMUM_KEYS,
    /**
     * A wall clock, and not `System.nanoTime`, because Bucket4j refuses anything else behind a
     * [ProxyManager]: a bucket that a second reader could pick up has to carry timestamps that
     * mean the same thing to both, and a monotonic counter means nothing outside its own process.
     * That is the price of a backend that can be swapped, and it is why the host's time being set
     * backwards would extend a wait rather than being ignored. Overridden by tests to move time
     * without waiting for it.
     */
    clock: TimeMeter = TimeMeter.SYSTEM_MILLISECONDS,
) {
    /**
     * One bandwidth, refilled greedily: the tokens arrive spread evenly across the window rather
     * than all at once at the end of it, so a key that has spent them all gets one more every
     * `window / capacity` instead of waiting for a tick.
     */
    private val configuration =
        BucketConfiguration
            .builder()
            .addLimit(
                Bandwidth
                    .builder()
                    .capacity(limit.capacity.toLong())
                    .refillGreedy(limit.capacity.toLong(), limit.window)
                    .build(),
            ).build()

    private val buckets: ProxyManager<String> =
        Bucket4jCaffeine
            .builderFor<String>(Caffeine.newBuilder().maximumSize(maximumKeys))
            .clientClock(clock)
            // no grace: a full bucket owes nobody a wait, so keeping it would only hold memory
            .expirationAfterWrite(ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(Duration.ZERO))
            .build()

    /**
     * Spends one attempt of [key], or refuses it. Atomic for each key: two requests that arrive
     * together spend two attempts, never the same one. A refusal spends nothing, so a caller that
     * keeps asking does not push its own wait further out.
     */
    fun tryConsume(key: String): RateLimitDecision {
        val probe = buckets.getProxy(key) { configuration }.tryConsumeAndReturnRemaining(1)

        return if (probe.isConsumed) {
            RateLimitDecision.Allowed
        } else {
            RateLimitDecision.Refused(Duration.ofNanos(probe.nanosToWaitForRefill))
        }
    }

    companion object {
        /**
         * Enough for every client an endpoint of this application sees inside a window, and small
         * enough that the map cannot grow past a few megabytes.
         */
        const val DEFAULT_MAXIMUM_KEYS = 100_000L
    }
}
