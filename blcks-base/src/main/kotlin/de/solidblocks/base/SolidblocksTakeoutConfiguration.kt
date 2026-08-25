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
)
