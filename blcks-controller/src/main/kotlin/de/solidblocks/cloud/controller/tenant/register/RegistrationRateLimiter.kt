package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.cloud.backend.ratelimit.RateLimitDecision
import de.solidblocks.cloud.backend.ratelimit.RateLimitKeys
import de.solidblocks.cloud.backend.ratelimit.RateLimiter
import de.solidblocks.cloud.controller.utils.RateLimitedException
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component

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

    private val global = RateLimiter(properties.rateLimit.global, maximumKeys = 1)

    fun checkRegister(
        clientAddress: String,
        email: String,
    ) = check("register", clientAddress, email, register, registerPerEmail)

    fun checkResend(
        clientAddress: String,
        email: String,
    ) = check("resend", clientAddress, email, resend, resendPerEmail)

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
            log.info { "$endpoint refused by the $scope rate limit" }

            throw RateLimitedException(decision.retryAfter)
        }
    }

    companion object {
        private const val GLOBAL_KEY = "global"
    }
}
