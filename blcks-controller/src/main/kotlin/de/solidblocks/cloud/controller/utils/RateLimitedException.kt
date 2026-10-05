package de.solidblocks.cloud.controller.utils

import java.time.Duration

class RateLimitedException(
    val retryAfter: Duration,
    message: String = MESSAGE,
) : RuntimeException(message) {
    companion object {
        const val MESSAGE = "too many requests, try again later"
    }
}
