package de.solidblocks.cloud.backend.artifact

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.ratelimit.RateLimit
import de.solidblocks.cloud.controller.utils.RateLimitedException
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

/** The brake on how often one tenant may upload artifacts. Refill is `RateLimiterTest`'s subject. */
class ArtifactUploadRateLimiterTest {
    private fun limiter() = ArtifactUploadRateLimiter(RateLimit(capacity = 2, window = WINDOW))

    private fun tenant() = TenantId(UUID.randomUUID())

    @Test
    fun `a tenant may upload only so often`() {
        val limiter = limiter()
        val tenant = tenant()

        limiter.checkRequest(tenant)
        limiter.checkRequest(tenant)

        val retryAfter = shouldThrow<RateLimitedException> { limiter.checkRequest(tenant) }.retryAfter
        retryAfter shouldBeGreaterThan Duration.ZERO
        retryAfter shouldBeLessThanOrEqualTo WINDOW
    }

    @Test
    fun `another tenant is not held back by the first one`() {
        val limiter = limiter()
        val tenant = tenant()
        limiter.checkRequest(tenant)
        limiter.checkRequest(tenant)

        shouldNotThrowAny { limiter.checkRequest(tenant()) }
    }

    @Test
    fun `the default allows a burst of uploads`() {
        val limiter = ArtifactUploadRateLimiter()
        val tenant = tenant()

        shouldNotThrowAny { repeat(ArtifactUploadRateLimiter.DEFAULT_LIMIT.capacity) { limiter.checkRequest(tenant) } }
        shouldThrow<RateLimitedException> { limiter.checkRequest(tenant) }
    }

    companion object {
        private val WINDOW = Duration.ofHours(1)
    }
}
