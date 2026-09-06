package de.solidblocks.cloud.backend.ratelimit

import java.time.Duration

/**
 * How often one key may do something: [capacity] attempts, and a bucket that refills evenly over
 * [window]. A key that has been quiet may therefore spend [capacity] attempts at once, and a key
 * that has spent them all gets one more every `window / capacity`.
 */
data class RateLimit(
    val capacity: Int,
    val window: Duration,
) {
    init {
        require(capacity > 0) { "capacity must be positive" }
        require(!window.isZero && !window.isNegative) { "window must be positive" }
    }
}
