package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.SolidblocksTakeoutConfiguration
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.cloud.backend.ratelimit.RateLimitDecision
import de.solidblocks.cloud.backend.ratelimit.RateLimiter
import de.solidblocks.cloud.controller.utils.RateLimitedException
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * What keeps one deployment from being exported over and over. An export runs a command on the
 * deployment's machine and leaves an archive in the tenant's bucket, so a caller that asks again
 * as soon as the last one finished can keep a machine busy for as long as it likes; the pending
 * index stops two at once and nothing stops the next one.
 *
 * Counted per deployment, which is the granularity the rest of the takeout code has: the pending
 * slot is per deployment, and a service that runs in two environments is two deployments, each
 * with data of its own to export.
 *
 * The key is the deployment id as it is, without the digest [RateLimitKeys] puts on the sign-up
 * keys. That class exists to keep PII out of the buckets; an id names a row rather than a person,
 * and it is already in the log lines of this package.
 */
@Component
class TakeoutRateLimiter(
    configuration: SolidblocksTakeoutConfiguration,
) {
    private val log = KotlinLogging.logger {}

    private val limiter = RateLimiter(configuration.requestLimit)

    /**
     * Spends this deployment's allowance for a takeout. Call it only where a takeout would be
     * created: a request handed the one already in flight has to cost nothing, or a console
     * polling a running export would spend the allowance for the next one.
     *
     * @throws RateLimitedException when the deployment has no allowance left, carrying how long
     * until it has.
     */
    fun checkRequest(deployment: DeploymentId) {
        val decision = limiter.tryConsume(deployment.uuid.toString())
        if (decision !is RateLimitDecision.Refused) {
            return
        }

        // the id and the wait, which is what the caller is told as well; no tenant, no service
        // name and nothing about who asked
        log.info { "refused a takeout of deployment ${deployment.uuid}, ${decision.retryAfter.toSeconds()} seconds left" }

        throw RateLimitedException(
            decision.retryAfter,
            "a takeout of this deployment was requested recently, the next one can be requested ${inWords(decision.retryAfter)}",
        )
    }

    /**
     * The wait as a reader would say it. Rounded up, so a caller that waits exactly this long is
     * not refused a second time for the seconds that were dropped.
     */
    private fun inWords(retryAfter: Duration): String {
        val minutes = (retryAfter.toSeconds() + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE
        return when (minutes) {
            0L -> "in a moment"
            1L -> "in a minute"
            else -> "in $minutes minutes"
        }
    }

    companion object {
        private const val SECONDS_PER_MINUTE = 60L
    }
}
