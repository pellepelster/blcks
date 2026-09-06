package de.solidblocks.cloud.controller.utils

import java.time.Duration

/**
 * The caller has made too many of these requests. [retryAfter] is how long the endpoint asks them
 * to wait, and reaches them as the `Retry-After` header.
 *
 * The message is deliberately the same whichever limit was reached: which one it was would tell an
 * unauthenticated caller something about the address they submitted.
 */
class RateLimitedException(
    val retryAfter: Duration,
) : RuntimeException(MESSAGE) {
    companion object {
        const val MESSAGE = "too many requests, try again later"
    }
}
