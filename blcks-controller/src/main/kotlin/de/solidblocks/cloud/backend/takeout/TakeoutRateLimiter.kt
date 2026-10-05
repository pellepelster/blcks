package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.SolidblocksTakeoutConfiguration
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.cloud.backend.ratelimit.RateLimitDecision
import de.solidblocks.cloud.backend.ratelimit.RateLimiter
import de.solidblocks.cloud.controller.utils.RateLimitedException
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class TakeoutRateLimiter(
    configuration: SolidblocksTakeoutConfiguration,
) {
    private val log = KotlinLogging.logger {}

    private val limiter = RateLimiter(configuration.requestLimit)

    fun checkRequest(deployment: DeploymentId) {
        val decision = limiter.tryConsume(deployment.uuid.toString())
        if (decision !is RateLimitDecision.Refused) {
            return
        }

        log.info { "refused a takeout of deployment ${deployment.uuid}, ${decision.retryAfter.toSeconds()} seconds left" }

        throw RateLimitedException(
            decision.retryAfter,
            "a takeout of this deployment was requested recently, the next one can be requested ${inWords(decision.retryAfter)}",
        )
    }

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
