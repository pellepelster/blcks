package de.solidblocks.cloud.backend.s3

import de.solidblocks.s3.S3Properties
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.FilesystemBinaryStorage
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.nio.file.Path

@Configuration
class StorageConfiguration {
    @Bean
    fun binaryStorage(s3Properties: S3Properties): BinaryStorage = FilesystemBinaryStorage(Path.of(s3Properties.dataDir))
}
