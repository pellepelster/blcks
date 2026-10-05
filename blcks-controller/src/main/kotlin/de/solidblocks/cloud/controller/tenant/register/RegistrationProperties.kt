package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.base.ratelimit.RateLimit
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "solidblocks.registration")
data class RegistrationProperties(
    val rateLimit: RateLimits = RateLimits(),
) {
    data class RateLimits(
        val register: RateLimit = RateLimit(capacity = 5, window = Duration.ofHours(1)),
        val registerPerEmail: RateLimit = RateLimit(capacity = 3, window = Duration.ofHours(1)),
        val resend: RateLimit = RateLimit(capacity = 5, window = Duration.ofHours(1)),
        val resendPerEmail: RateLimit = RateLimit(capacity = 3, window = Duration.ofHours(1)),
        val global: RateLimit = RateLimit(capacity = 100, window = Duration.ofHours(1)),
    )
}
