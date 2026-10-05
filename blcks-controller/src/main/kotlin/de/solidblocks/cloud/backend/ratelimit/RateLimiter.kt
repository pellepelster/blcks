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

class RateLimiter(
    limit: RateLimit,
    maximumKeys: Long = DEFAULT_MAXIMUM_KEYS,
    clock: TimeMeter = TimeMeter.SYSTEM_MILLISECONDS,
) {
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
            .expirationAfterWrite(ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(Duration.ZERO))
            .build()

    fun tryConsume(key: String): RateLimitDecision {
        val probe = buckets.getProxy(key) { configuration }.tryConsumeAndReturnRemaining(1)

        return if (probe.isConsumed) {
            RateLimitDecision.Allowed
        } else {
            RateLimitDecision.Refused(Duration.ofNanos(probe.nanosToWaitForRefill))
        }
    }

    companion object {
        const val DEFAULT_MAXIMUM_KEYS = 100_000L
    }
}
