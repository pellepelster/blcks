package de.solidblocks.base.ratelimit

import java.time.Duration

data class RateLimit(
    val capacity: Int,
    val window: Duration,
) {
    init {
        require(capacity > 0) { "capacity must be positive" }
        require(!window.isZero && !window.isNegative) { "window must be positive" }
    }
}
