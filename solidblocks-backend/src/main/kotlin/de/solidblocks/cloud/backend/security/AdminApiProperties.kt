package de.solidblocks.cloud.backend.security

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Configuration for the admin API token used to authenticate privileged,
 * non-user callers (see [AdminApiTokenAuthenticationFilter]).
 *
 * @property token the admin token. When left unset (or blank) a random token is
 *   generated at startup and logged once (see [AdminApiConfig]).
 */
@ConfigurationProperties(prefix = "admin-api")
data class AdminApiProperties(
    val token: String? = null,
)
