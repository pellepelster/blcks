package de.solidblocks.cloud.controller.utils

import java.time.Duration

/**
 * The caller has made too many of these requests. [retryAfter] is how long the endpoint asks them
 * to wait and reaches them as the `Retry-After` header.
 *
 * The message reaches the caller as the body of the 429, so a limit that would give away something
 * by naming itself passes none and gets [MESSAGE]. The sign-up limits are that case; a limit on an
 * endpoint the caller is authenticated for can say what it is waiting for.
 */
class RateLimitedException(
    val retryAfter: Duration,
    message: String = MESSAGE,
) : RuntimeException(message) {
    companion object {
        const val MESSAGE = "too many requests, try again later"
    }
}
