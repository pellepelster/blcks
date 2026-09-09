package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.SolidblocksTakeoutConfiguration
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.ratelimit.RateLimit
import de.solidblocks.cloud.controller.utils.RateLimitedException
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

/**
 * The brake on how often one deployment may be exported. Time does not move here: that a bucket
 * refills is `RateLimiterTest`'s subject, and this covers what the takeout gives it and says.
 */
class TakeoutRateLimiterTest {
    private fun limiter(capacity: Int = 1) =
        TakeoutRateLimiter(
            SolidblocksTakeoutConfiguration(requestLimit = RateLimit(capacity, WINDOW)),
        )

    private fun deployment() = DeploymentId(UUID.randomUUID())

    @Test
    fun `one deployment may be exported only so often`() {
        val limiter = limiter()
        val deployment = deployment()

        limiter.checkRequest(deployment)

        val retryAfter = shouldThrow<RateLimitedException> { limiter.checkRequest(deployment) }.retryAfter
        retryAfter shouldBeGreaterThan Duration.ZERO
        retryAfter shouldBeLessThanOrEqualTo WINDOW
    }

    @Test
    fun `another deployment is not held back by the first one`() {
        val limiter = limiter()

        limiter.checkRequest(deployment())

        // a service in two environments is two deployments, and each holds its own data
        shouldNotThrowAny { limiter.checkRequest(deployment()) }
    }

    @Test
    fun `the refusal says how long to wait, in words a reader can act on`() {
        val limiter = limiter()
        val deployment = deployment()
        limiter.checkRequest(deployment)

        val message = shouldThrow<RateLimitedException> { limiter.checkRequest(deployment) }.message

        // rounded up from just under the window, so the wait it names is one a retry can trust
        message.shouldContain("in 15 minutes")
    }

    @Test
    fun `a refusal spends nothing, so asking again does not push the wait further out`() {
        val limiter = limiter()
        val deployment = deployment()
        limiter.checkRequest(deployment)

        val first = shouldThrow<RateLimitedException> { limiter.checkRequest(deployment) }.retryAfter
        val second = shouldThrow<RateLimitedException> { limiter.checkRequest(deployment) }.retryAfter

        // time only moves forwards between the two, so the second wait can only be the shorter one
        second shouldBeLessThanOrEqualTo first
    }

    @Test
    fun `a raised capacity is what puts the brake out of the way`() {
        val limiter = limiter(capacity = 3)
        val deployment = deployment()

        repeat(3) { limiter.checkRequest(deployment) }

        shouldThrow<RateLimitedException> { limiter.checkRequest(deployment) }
    }

    companion object {
        private val WINDOW = Duration.ofMinutes(15)
    }
}
