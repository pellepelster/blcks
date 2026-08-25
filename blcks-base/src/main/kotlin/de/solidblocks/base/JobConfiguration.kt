package de.solidblocks.base

/**
 * The cadences of one entity type's recurring jobs. Every type owning jobs configures its own
 * under `solidblocks.<type>`, so a slow diff on one type does not force the same interval on
 * the rest.
 *
 * A type without a health check job - deployments - still inherits the health check intervals;
 * one shape for every type is worth more than the two properties it leaves unread.
 */
open class JobConfiguration(
    /** Seconds between diffs of an entity against its provider. */
    val diffCheckInterval: Int = DEFAULT_DIFF_CHECK_INTERVAL,
    /** Seconds between health checks while an entity is healthy. */
    val healthCheckInterval: Int = DEFAULT_HEALTH_CHECK_INTERVAL,
    /** Seconds between health checks while an entity is unhealthy, for faster recovery detection. */
    val healthCheckFailedInterval: Int = DEFAULT_HEALTH_CHECK_FAILED_INTERVAL,
    /** The configuration prefix these intervals are bound from, so a rejection names the key at fault. */
    prefix: String = "solidblocks",
) {
    init {
        require(diffCheckInterval > 0) { "$prefix.diff-check-interval must be > 0" }
        require(healthCheckInterval > 0) { "$prefix.health-check-interval must be > 0" }
        require(healthCheckFailedInterval > 0) { "$prefix.health-check-failed-interval must be > 0" }
    }

    companion object {
        const val DEFAULT_DIFF_CHECK_INTERVAL = 30

        const val DEFAULT_HEALTH_CHECK_INTERVAL = 30

        const val DEFAULT_HEALTH_CHECK_FAILED_INTERVAL = 15
    }
}
