package de.solidblocks.base

import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_DIFF_CHECK_INTERVAL
import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_HEALTH_CHECK_FAILED_INTERVAL
import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_HEALTH_CHECK_INTERVAL
import org.springframework.boot.context.properties.ConfigurationProperties

/** Job cadences for tenants. */
@ConfigurationProperties(prefix = "solidblocks.tenants")
class SolidblocksTenantsConfiguration(
    diffCheckInterval: Int = DEFAULT_DIFF_CHECK_INTERVAL,
    healthCheckInterval: Int = DEFAULT_HEALTH_CHECK_INTERVAL,
    healthCheckFailedInterval: Int = DEFAULT_HEALTH_CHECK_FAILED_INTERVAL,
) : JobConfiguration(diffCheckInterval, healthCheckInterval, healthCheckFailedInterval, "solidblocks.tenants")
