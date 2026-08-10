package de.solidblocks.s3

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Configuration for the S3 compatible API. Credentials and bucket access are not
 * configured here — the embedding application provides an [S3AccessCallback] bean.
 *
 * @property dataDir filesystem directory the [de.solidblocks.s3.storage.FilesystemStorageBackend] stores objects in
 * @property dataDirWeb directory the same data is visible under for the web server
 *   serving static page files from it (bind mounts may give it a different view);
 *   defaults to [dataDir]
 * @property maxClockSkew maximum allowed difference between the request's `x-amz-date` and the server clock
 */
@ConfigurationProperties(prefix = "solidblocks.s3")
data class S3Properties(
    val dataDir: String,
    val dataDirWeb: String = dataDir,
    val maxClockSkew: Duration = Duration.ofMinutes(15),
) {
    init {
        require(dataDir.isNotBlank()) { "solidblocks.s3.data-dir must not be blank" }
    }
}
