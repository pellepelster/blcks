package de.solidblocks.cloud.backend.ratelimit

import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Duration

/** Time is a parameter here: every test moves the clock rather than waiting for it. */
class RateLimiterTest {
    private var now = 0L

    private fun limiter(
        capacity: Int = 3,
        window: Duration = Duration.ofMinutes(1),
    ) = RateLimiter(RateLimit(capacity, window), nanoTime = { now })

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
