package de.solidblocks.s3

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * [dataDirWeb] is the directory the same data is visible under for the web server serving static page
 * files from it - a bind mount may give it a different view.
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
