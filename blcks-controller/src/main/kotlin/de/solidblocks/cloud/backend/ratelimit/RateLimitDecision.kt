package de.solidblocks.cloud.backend.ratelimit

import java.time.Duration

sealed interface RateLimitDecision {
    data object Allowed : RateLimitDecision

    data class Refused(
        val retryAfter: Duration,
    ) : RateLimitDecision
}
