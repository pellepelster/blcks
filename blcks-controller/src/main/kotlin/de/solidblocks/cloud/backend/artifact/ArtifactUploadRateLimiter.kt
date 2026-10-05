package de.solidblocks.cloud.backend.artifact

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.ratelimit.RateLimit
import de.solidblocks.cloud.backend.ratelimit.RateLimitDecision
import de.solidblocks.cloud.backend.ratelimit.RateLimiter
import de.solidblocks.cloud.controller.utils.RateLimitedException
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class ArtifactUploadRateLimiter internal constructor(
    limit: RateLimit,
) {
    @Autowired
    constructor() : this(DEFAULT_LIMIT)

    private val log = KotlinLogging.logger {}

    private val limiter = RateLimiter(limit)

    fun checkRequest(tenant: TenantId) {
        val decision = limiter.tryConsume(tenant.uuid.toString())
        if (decision !is RateLimitDecision.Refused) {
            return
        }

        log.info { "refused an artifact upload of tenant ${tenant.uuid}, ${decision.retryAfter.toSeconds()} seconds left" }

        throw RateLimitedException(decision.retryAfter, "too many artifact uploads, try again later")
    }

    companion object {
        val DEFAULT_LIMIT = RateLimit(capacity = 30, window = Duration.ofHours(1))
    }
}
