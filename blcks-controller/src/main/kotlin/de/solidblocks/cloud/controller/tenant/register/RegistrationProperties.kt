package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.cloud.backend.ratelimit.RateLimit
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * What the public sign-up endpoints allow. The defaults are the whole configuration: nothing in
 * `application.yml` sets them, and an environment that differs overrides
 * `solidblocks.registration.*` in its own profile.
 *
 * The numbers are invisible to a person and low enough that a Keycloak user and an email cannot be
 * spent in bulk. Somebody who mistypes an address registers again; nobody registers five accounts
 * an hour from one machine.
 */
@ConfigurationProperties(prefix = "solidblocks.registration")
data class RegistrationProperties(
    val rateLimit: RateLimits = RateLimits(),
) {
    data class RateLimits(
        /**
         * Per client address. A shared address (an office, a mobile carrier's NAT) is one key, so
         * this is the limit that has to leave room for several people behind one address.
         */
        val register: RateLimit = RateLimit(capacity = 5, window = Duration.ofHours(1)),
        /**
         * Per submitted email address, whether or not it belongs to anyone. It is what stops the
         * endpoint from being a way to send mail to an address from another machine each time.
         */
        val registerPerEmail: RateLimit = RateLimit(capacity = 3, window = Duration.ofHours(1)),
        /** Per client address, for the resend. */
        val resend: RateLimit = RateLimit(capacity = 5, window = Duration.ofHours(1)),
        /**
         * Per submitted email address, for the resend. Three at once for a person who clicks
         * "send it again" and then doubts it, and one more every twenty minutes after that.
         */
        val resendPerEmail: RateLimit = RateLimit(capacity = 3, window = Duration.ofHours(1)),
        /**
         * Every caller of both endpoints together. The per-address limits do nothing against a
         * flood spread over many addresses, which costs Keycloak's outbound mail rather than cpu.
         * Sized well above what the sign-up page sees.
         */
        val global: RateLimit = RateLimit(capacity = 100, window = Duration.ofHours(1)),
    )
}
