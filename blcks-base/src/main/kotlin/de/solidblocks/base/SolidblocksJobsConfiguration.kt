package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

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
) {
    init {
        require(!lockDuration.isNegative && !lockDuration.isZero) { "solidblocks.jobs.lock-duration must be > 0" }
    }

    companion object {
        /**
         * Long enough for the first provisioning of a machine: up to five minutes waiting for ssh,
         * then a playbook that installs a database from nothing.
         */
        val DEFAULT_LOCK_DURATION: Duration = Duration.ofMinutes(20)
    }
}
