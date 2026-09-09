package de.solidblocks.cloud.backend.ratelimit

import de.solidblocks.base.ratelimit.RateLimit
import io.github.bucket4j.TimeMeter
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Duration

/** Time is a parameter here: every test moves the clock rather than waiting for it. */
class RateLimiterTest {
    private var now = 0L

    /**
     * Declares itself wall-clock based, which is what a bucket behind a proxy manager requires,
     * and is a fair claim: it stands in for one, and nothing here reads a real clock.
     */
    private val clock =
        object : TimeMeter {
            override fun currentTimeNanos() = now

            override fun isWallClockBased() = true
        }

    private fun limiter(
        capacity: Int = 3,
        window: Duration = Duration.ofMinutes(1),
    ) = RateLimiter(RateLimit(capacity, window), clock = clock)

    private fun advance(duration: Duration) {
        now += duration.toNanos()
    }

    @Test
    fun `a key may spend its capacity and is refused after it`() {
        val limiter = limiter(capacity = 3)

        repeat(3) { limiter.tryConsume("key") shouldBe RateLimitDecision.Allowed }

        limiter.tryConsume("key").shouldBeInstanceOf<RateLimitDecision.Refused>()
    }

    @Test
    fun `keys are counted apart`() {
        val limiter = limiter(capacity = 1)

        limiter.tryConsume("one") shouldBe RateLimitDecision.Allowed
        limiter.tryConsume("two") shouldBe RateLimitDecision.Allowed
        limiter.tryConsume("one").shouldBeInstanceOf<RateLimitDecision.Refused>()
    }

    @Test
    fun `a refusal says how long the next token takes, and it is right`() {
        val limiter = limiter(capacity = 3, window = Duration.ofMinutes(3))

        repeat(3) { limiter.tryConsume("key") }
        val retryAfter = limiter.tryConsume("key").shouldBeInstanceOf<RateLimitDecision.Refused>().retryAfter

        // one token of a bucket that refills three of them over three minutes
        retryAfter shouldBeGreaterThan Duration.ofSeconds(59)
        retryAfter shouldBeLessThanOrEqualTo Duration.ofSeconds(60)

        // just before what it said, still refused; at it, allowed again
        advance(retryAfter.minusSeconds(1))
        limiter.tryConsume("key").shouldBeInstanceOf<RateLimitDecision.Refused>()
        advance(Duration.ofSeconds(1))
        limiter.tryConsume("key") shouldBe RateLimitDecision.Allowed
    }

    @Test
    fun `a bucket refills to its capacity and no further`() {
        val limiter = limiter(capacity = 2, window = Duration.ofMinutes(1))

        repeat(2) { limiter.tryConsume("key") }
        advance(Duration.ofHours(1))

        // an hour of refill is still two attempts, not sixty
        repeat(2) { limiter.tryConsume("key") shouldBe RateLimitDecision.Allowed }
        limiter.tryConsume("key").shouldBeInstanceOf<RateLimitDecision.Refused>()
    }
}
