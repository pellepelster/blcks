package de.solidblocks.cloud.backend.s3

import de.solidblocks.s3.S3Properties
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.FilesystemBinaryStorage
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.nio.file.Path

/**
 * The controller's blob store. Declaring it here is what makes the S3 API and everything else
 * that stores files (see `ArtifactService`) write through one instance below one root -
 * `S3Configuration` only builds its own when the embedding application provides none.
 */
@Configuration
class StorageConfiguration {
    @Bean
    fun binaryStorage(s3Properties: S3Properties): BinaryStorage = FilesystemBinaryStorage(Path.of(s3Properties.dataDir))
}
