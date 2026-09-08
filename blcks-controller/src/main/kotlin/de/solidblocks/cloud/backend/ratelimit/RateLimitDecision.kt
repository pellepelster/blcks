package de.solidblocks.cloud.backend.ratelimit

import java.time.Duration

/** What a [RateLimiter] answers an attempt with. */
sealed interface RateLimitDecision {
    /** The attempt is within the limit, and a token was spent on it. */
    data object Allowed : RateLimitDecision

    /**
     * The key has no token left. [retryAfter] is how long the next one takes to refill, which is
     * what the caller is told to wait.
     */
    data class Refused(
        val retryAfter: Duration,
    ) : RateLimitDecision
}
