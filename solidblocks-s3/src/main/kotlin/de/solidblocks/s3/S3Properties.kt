package de.solidblocks.s3

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Configuration for the S3 compatible API. Credentials and bucket access are not
 * configured here — the embedding application provides an [S3AccessCallback] bean.
 *
 * @property rootDir filesystem directory the [de.solidblocks.s3.storage.FilesystemStorageBackend] stores objects in
 * @property maxClockSkew maximum allowed difference between the request's `x-amz-date` and the server clock
 */
@ConfigurationProperties(prefix = "s3")
data class S3Properties(
    val rootDir: String,
    val maxClockSkew: Duration = Duration.ofMinutes(15),
) {
    init {
        require(rootDir.isNotBlank()) { "s3.root-dir must not be blank" }
    }
}
