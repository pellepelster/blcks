package de.solidblocks.cloud.backend.security

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks.admin")
data class SolidblocksAdminConfiguration(
    val token: String? = null,
)
