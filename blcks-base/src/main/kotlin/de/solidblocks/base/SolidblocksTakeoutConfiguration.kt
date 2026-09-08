package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties

/** How a requested takeout is retried, and how long its result is kept. */
@ConfigurationProperties(prefix = "solidblocks.takeout")
data class SolidblocksTakeoutConfiguration(
    /** Seconds between retries of a requested takeout until it completes. */
    val interval: Int = 60,
    val retentionDays: Int = 7,
    /** Must exceed the job's lock duration, or a slow export is failed while it is still writing. */
    val staleMinutes: Int = 60,
    /**
     * How long one command an export runs on a machine may take - a database dump, say. Must stay
     * below [staleMinutes]: a command still running when the sweeper reaches its takeout is failed
     * from underneath, so it has to give up first and say why.
     */
    val commandTimeoutMinutes: Int = 45,
)
