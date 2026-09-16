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

/**
 * Limits how often one tenant may upload artifacts. One upload can be as large as the multipart
 * ceiling (512MB), so a tenant that loops uploads uses controller bandwidth and temp disk.
 *
 * Counted per tenant, for all services and artifact types together. Each attempt that passes the
 * service lookup counts, also an attempt that is refused later: the client sends the bytes all the
 * same.
 *
 * The key is the tenant id, which names a row and not a person (see `TakeoutRateLimiter`).
 */
@Component
class ArtifactUploadRateLimiter internal constructor(
    limit: RateLimit,
) {
    @Autowired
    constructor() : this(DEFAULT_LIMIT)

    private val log = KotlinLogging.logger {}

    private val limiter = RateLimiter(limit)

    /** @throws RateLimitedException when the tenant has no uploads left in the window. */
    fun checkRequest(tenant: TenantId) {
        val decision = limiter.tryConsume(tenant.uuid.toString())
        if (decision !is RateLimitDecision.Refused) {
            return
        }

        log.info { "refused an artifact upload of tenant ${tenant.uuid}, ${decision.retryAfter.toSeconds()} seconds left" }

        throw RateLimitedException(decision.retryAfter, "too many artifact uploads, try again later")
    }

    companion object {
        /** Enough for a developer who deploys frequently. A loop of uploads stops after the burst. */
        val DEFAULT_LIMIT = RateLimit(capacity = 30, window = Duration.ofHours(1))
    }
}
