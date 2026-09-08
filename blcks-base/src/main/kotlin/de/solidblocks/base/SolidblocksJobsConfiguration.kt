package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration
import kotlin.math.abs

/**
 * What every entity job shares, as opposed to one entity type's cadence (see [JobConfiguration]).
 */
@ConfigurationProperties(prefix = "solidblocks.jobs")
class SolidblocksJobsConfiguration(
    /**
     * How long a run holds its lock before shedlock lets somebody else take it.
     *
     * It has to outlast the longest run it guards, because a lock that expires mid-run lets a
     * second run start on the same work. It is bounded rather than held for good, so a controller
     * killed mid-run leaves no entity locked; a restart clears the table anyway.
     */
    val lockDuration: Duration = DEFAULT_LOCK_DURATION,
    /**
     * The part of an interval a recurring job's first fire is moved into, as a fraction; see
     * [jitterMillis]. Zero switches the jitter off, which is what a test that measures the time
     * to the first fire wants.
     */
    val jitterFactor: Double = DEFAULT_JITTER_FACTOR,
) {
    init {
        require(!lockDuration.isNegative && !lockDuration.isZero) { "solidblocks.jobs.lock-duration must be > 0" }
        require(jitterFactor in 0.0..1.0) { "solidblocks.jobs.jitter-factor must be between 0.0 and 1.0" }
    }

    /**
     * The offset the first fire of a recurring job is moved by, in milliseconds, somewhere in
     * `[0, intervalSeconds * jitterFactor)`.
     *
     * Every entity of a type shares one interval, so triggers built in one loop - the jobs of all
     * existing entities at start, or the diff and the health check of one entity - fire together
     * and stay in step for good. A phase of its own for each keeps them apart.
     *
     * Derived from [seed] rather than drawn at random: a job is scheduled again at every start and
     * whenever its entity's jobs are rebuilt, and a new offset each time would move the fire
     * further away every round. The same seed answers the same offset, so an entity keeps its
     * place across restarts.
     */
    fun jitterMillis(
        seed: String,
        intervalSeconds: Int,
    ): Long {
        val window = (intervalSeconds * 1000L * jitterFactor).toLong()
        if (window <= 0) {
            return 0
        }

        // abs of the hash, but Int.MIN_VALUE has no positive counterpart, so it is widened first.
        return abs(seed.hashCode().toLong()) % window
    }

    companion object {
        /**
         * Long enough for the first provisioning of a machine: up to five minutes waiting for ssh,
         * then a playbook that installs a database from nothing.
         */
        val DEFAULT_LOCK_DURATION: Duration = Duration.ofMinutes(20)

        /**
         * A quarter of the interval spreads the jobs over enough of it for the scheduler's worker
         * threads, and keeps the delay it adds to a first fire small.
         */
        const val DEFAULT_JITTER_FACTOR = 0.25
    }
}
