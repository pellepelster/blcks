package de.solidblocks.cloud.backend.s3

import de.solidblocks.s3.S3AccessCallback
import de.solidblocks.s3.S3AccessResult
import de.solidblocks.s3.S3Operation
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.security.SecureRandom
import java.util.Base64

/**
 * Access control for the S3 API: a single statically configured credential that may
 * access every bucket. Placeholder until bucket access is tied to the domain model
 * (tenants/environments).
 */
@Configuration
@EnableConfigurationProperties(SolidblocksS3Configuration::class)
class S3AccessConfig {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun s3AccessCallback(properties: SolidblocksS3Configuration): S3AccessCallback {
        val accessKey =
            properties.accessKey?.takeIf { it.isNotBlank() } ?: generateSecret().also {
                log.warn("no s3 access key configured, generated a random one: {}", it)
            }
        val secretKey =
            properties.secretKey?.takeIf { it.isNotBlank() } ?: generateSecret().also {
                log.warn("no s3 secret key configured, generated a random one: {}", it)
            }

        return object : S3AccessCallback {
            override fun resolveSecretKey(accessKeyId: String) = if (accessKeyId == accessKey) secretKey else null

            override fun checkAccess(
                accessKeyId: String,
                bucket: String,
                operation: S3Operation,
                key: String?,
            ) = S3AccessResult.GRANTED
        }
    }

    private fun generateSecret(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
