package de.solidblocks.s3

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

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
