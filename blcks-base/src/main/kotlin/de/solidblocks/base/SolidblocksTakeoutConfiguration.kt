package de.solidblocks.base

import de.solidblocks.base.ratelimit.RateLimit
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** How a requested takeout is retried, how often one may be asked for, and how long its result is kept. */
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
    /**
     * How often one deployment may be asked to export itself, counted per deployment (see
     * `TakeoutRateLimiter`). A capacity of one is a takeout every fifteen minutes with nothing
     * saved up: with a single token there is no burst to spend.
     *
     * An export runs a command on a machine and leaves an archive in the tenant's bucket for the
     * retention window, so it is the most expensive thing a tenant can ask for and the one worth
     * a brake. An operator who wants the brake out of the way raises the capacity rather than
     * setting a zero, which [RateLimit] refuses.
     */
    val requestLimit: RateLimit = RateLimit(capacity = 1, window = Duration.ofMinutes(15)),
)
