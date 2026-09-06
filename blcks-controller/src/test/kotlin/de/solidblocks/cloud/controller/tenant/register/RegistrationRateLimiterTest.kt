package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.cloud.backend.ratelimit.RateLimit
import de.solidblocks.cloud.controller.utils.RateLimitedException
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.comparables.shouldBeGreaterThan
import org.junit.jupiter.api.Test
import java.time.Duration

/** Each of the three counts a different abuse, so each is refused on its own. */
class RegistrationRateLimiterTest {
    private fun limiter(
        register: Int = 100,
        perEmail: Int = 100,
        global: Int = 100,
    ) = RegistrationRateLimiter(
        RegistrationProperties(
            RegistrationProperties.RateLimits(
                register = RateLimit(register, WINDOW),
                registerPerEmail = RateLimit(perEmail, WINDOW),
                resend = RateLimit(register, WINDOW),
                resendPerEmail = RateLimit(perEmail, WINDOW),
                global = RateLimit(global, WINDOW),
            ),
        ),
    )

    @Test
    fun `one address may register only so often, whatever it registers`() {
        val limiter = limiter(register = 2)

        limiter.checkRegister("198.51.100.7", "one@example.com")
        limiter.checkRegister("198.51.100.7", "two@example.com")

        shouldThrow<RateLimitedException> {
            limiter.checkRegister("198.51.100.7", "three@example.com")
        }.retryAfter shouldBeGreaterThan Duration.ZERO

        // another caller is not held back by the first one
        shouldNotThrowAny { limiter.checkRegister("198.51.100.8", "four@example.com") }
    }

    @Test
    fun `one address may be registered only so often, from however many machines`() {
        val limiter = limiter(perEmail = 2)

        limiter.checkRegister("198.51.100.7", "person@example.com")
        limiter.checkRegister("198.51.100.8", "person@example.com")

        shouldThrow<RateLimitedException> { limiter.checkRegister("198.51.100.9", "person@example.com") }
        shouldNotThrowAny { limiter.checkRegister("198.51.100.9", "other@example.com") }
    }

    @Test
    fun `the global limit holds when every caller stays under their own`() {
        val limiter = limiter(global = 2)

        limiter.checkRegister("198.51.100.7", "one@example.com")
        limiter.checkRegister("198.51.100.8", "two@example.com")

        shouldThrow<RateLimitedException> { limiter.checkRegister("198.51.100.9", "three@example.com") }
    }

    @Test
    fun `the resend is counted apart from the registration`() {
        val limiter = limiter(register = 1)

        limiter.checkRegister("198.51.100.7", "person@example.com")

        shouldThrow<RateLimitedException> { limiter.checkRegister("198.51.100.7", "person@example.com") }
        shouldNotThrowAny { limiter.checkResend("198.51.100.7", "person@example.com") }
    }

    companion object {
        private val WINDOW: Duration = Duration.ofHours(1)
    }
}
