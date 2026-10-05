package de.solidblocks.base

open class JobConfiguration(
    val diffCheckInterval: Int = DEFAULT_DIFF_CHECK_INTERVAL,
    val healthCheckInterval: Int = DEFAULT_HEALTH_CHECK_INTERVAL,
    val healthCheckFailedInterval: Int = DEFAULT_HEALTH_CHECK_FAILED_INTERVAL,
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
