package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks.limits")
data class SolidblocksLimitsConfiguration(
    val environmentsPerTenant: Int = 1,
    val serversPerEnvironment: Int = 2,
) {
    init {
        require(environmentsPerTenant >= 1) {
            "solidblocks.limits.environments-per-tenant must be at least 1"
        }
        require(serversPerEnvironment >= 1) {
            "solidblocks.limits.servers-per-environment must be at least 1"
        }
    }
}
