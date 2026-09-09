package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.cloud.backend.ratelimit.RateLimitDecision
import de.solidblocks.cloud.backend.ratelimit.RateLimitKeys
import de.solidblocks.cloud.backend.ratelimit.RateLimiter
import de.solidblocks.cloud.controller.utils.RateLimitedException
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component

/**
 * What keeps the two public sign-up endpoints from making Keycloak users and sending mail in bulk.
 * They are the only endpoints an unauthenticated caller can make the application do lasting work
 * with, so they are the only ones that count what a caller has done.
 *
 * Every request is counted three times - the caller's address, the address they submitted, and
 * everyone together - because each answers a different abuse: many accounts from one machine, one
 * address mailed from many machines, and a flood spread thin enough to stay under both.
 *
 * The counting is per process and lost on a restart, so a restart forgives what a caller spent.
 * The limits are a brake on bulk, not an audited quota.
 */
@Component
class RegistrationRateLimiter(
    properties: RegistrationProperties,
) {
    private val log = KotlinLogging.logger {}

    private val keys = RateLimitKeys()

    private val register = RateLimiter(properties.rateLimit.register)
    private val registerPerEmail = RateLimiter(properties.rateLimit.registerPerEmail)
    private val resend = RateLimiter(properties.rateLimit.resend)
    private val resendPerEmail = RateLimiter(properties.rateLimit.resendPerEmail)

    // one bucket, so one key
    private val global = RateLimiter(properties.rateLimit.global, maximumKeys = 1)

    /** @throws RateLimitedException when this caller, this address, or everyone has had enough. */
    fun checkRegister(
        clientAddress: String,
        email: String,
    ) = check("register", clientAddress, email, register, registerPerEmail)

    /** @throws RateLimitedException when this caller, this address, or everyone has had enough. */
    fun checkResend(
        clientAddress: String,
        email: String,
    ) = check("resend", clientAddress, email, resend, resendPerEmail)

    /**
     * The caller's own limits are read before the shared one, so a caller over their own limit is
     * told their own wait. A request refused by the second limit has already spent a token of the
     * first, on purpose: it was an attempt, and a refused caller makes no free ones.
     */
    private fun check(
        endpoint: String,
        clientAddress: String,
        email: String,
        perAddress: RateLimiter,
        perEmail: RateLimiter,
    ) {
        enforce(endpoint, "address", perAddress.tryConsume(keys.forAddress(clientAddress)))
        enforce(endpoint, "email", perEmail.tryConsume(keys.forEmail(email)))
        enforce(endpoint, "global", global.tryConsume(GLOBAL_KEY))
    }

    private fun enforce(
        endpoint: String,
        scope: String,
        decision: RateLimitDecision,
    ) {
        if (decision is RateLimitDecision.Refused) {
            // names the limit and nothing about who reached it: the address of a caller and the
            // one they submitted are both PII, and the digests the limiter holds say no more
            log.info { "$endpoint refused by the $scope rate limit" }

            // and no message of its own, so the answer is the same whichever of the three
            // refused: naming one would tell an unauthenticated caller whether the address they
            // submitted has been seen before
            throw RateLimitedException(decision.retryAfter)
        }
    }

    companion object {
        private const val GLOBAL_KEY = "global"
    }
}
