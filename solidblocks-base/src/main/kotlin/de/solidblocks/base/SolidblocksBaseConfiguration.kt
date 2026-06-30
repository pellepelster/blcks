package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks")
data class SolidblocksBaseConfiguration(
    val instance: String = "local",
    val prod: Boolean = false,
    val secretKey: String = INSECURE_DEFAULT_SECRET_KEY,
    val rootDomain: String? = null,
    val debug: Boolean = false,
    val diffCheckInterval: Int = 30,
    val healthCheckInterval: Int = 30,
    ) {
    init {
        // The default key is only acceptable for local/test runs; a production instance must supply
        // its own so secrets are never encrypted with a publicly known key.
        require(!prod || (secretKey.isNotBlank() && secretKey != INSECURE_DEFAULT_SECRET_KEY)) {
            "solidblocks.secret-key must be set to a non-default value when solidblocks.prod=true"
        }
    }

    companion object {
        const val INSECURE_DEFAULT_SECRET_KEY = "insecure-default-secret-key"
    }
}
