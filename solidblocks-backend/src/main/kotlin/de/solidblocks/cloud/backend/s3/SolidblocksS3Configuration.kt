package de.solidblocks.cloud.backend.s3

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Static credential for the S3 API's [S3AccessConfig] callback.
 *
 * @property accessKey SigV4 access key id, a random one is generated when unset
 * @property secretKey SigV4 secret key, a random one is generated when unset
 */
@ConfigurationProperties(prefix = "solidblocks.s3")
data class SolidblocksS3Configuration(
    val accessKey: String? = null,
    val secretKey: String? = null,
)
