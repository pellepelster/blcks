package de.solidblocks.base

import de.solidblocks.base.ratelimit.RateLimit
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "solidblocks.takeout")
data class SolidblocksTakeoutConfiguration(
    val interval: Int = 60,
    val retentionDays: Int = 7,
    val staleMinutes: Int = 60,
    val commandTimeoutMinutes: Int = 45,
    val requestLimit: RateLimit = RateLimit(capacity = 1, window = Duration.ofMinutes(15)),
)
