package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration
import kotlin.math.abs

@ConfigurationProperties(prefix = "solidblocks.jobs")
class SolidblocksJobsConfiguration(
    val lockDuration: Duration = DEFAULT_LOCK_DURATION,
    val jitterFactor: Double = DEFAULT_JITTER_FACTOR,
) {
    init {
        require(!lockDuration.isNegative && !lockDuration.isZero) { "solidblocks.jobs.lock-duration must be > 0" }
        require(jitterFactor in 0.0..1.0) { "solidblocks.jobs.jitter-factor must be between 0.0 and 1.0" }
    }

    fun jitterMillis(
        seed: String,
        intervalSeconds: Int,
    ): Long {
        val window = (intervalSeconds * 1000L * jitterFactor).toLong()
        if (window <= 0) {
            return 0
        }

        return abs(seed.hashCode().toLong()) % window
    }

    companion object {
        val DEFAULT_LOCK_DURATION: Duration = Duration.ofMinutes(20)

        const val DEFAULT_JITTER_FACTOR = 0.25
    }
}
