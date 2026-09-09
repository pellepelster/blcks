package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * How many of a resource one holder may have at a time. The numbers are the installation's, not a
 * tenant's: there is no per-tenant plan to read them from, so every tenant of one installation gets
 * the same ceiling.
 *
 * The defaults are the production numbers. Every other environment raises them, so a limit only
 * bites where it is meant to; see `application-local.yml`, `application-test.yml` and the
 * `BLCKS_MAX_*` variables in `environments/modules/ansible/site.yml`.
 *
 * There is no value that means unlimited. An installation that wants no practical ceiling sets a
 * large number, which keeps every reader of these to one case.
 */
@ConfigurationProperties(prefix = "solidblocks.limits")
data class SolidblocksLimitsConfiguration(
    /**
     * Environments one tenant may hold, its default environment counted. A deleted environment
     * holds no bucket, no network and no jobs, so it takes no slot.
     */
    val environmentsPerTenant: Int = 1,
    /**
     * Servers one environment may hold. A server whose destroy was only asked for still holds a
     * machine, so it takes a slot until that machine is gone.
     */
    val serversPerEnvironment: Int = 2,
) {
    init {
        // Registration gives every tenant a default environment, so a value of 0 would be an
        // installation nobody can register with.
        require(environmentsPerTenant >= 1) {
            "solidblocks.limits.environments-per-tenant must be at least 1"
        }
        require(serversPerEnvironment >= 1) {
            "solidblocks.limits.servers-per-environment must be at least 1"
        }
    }
}
