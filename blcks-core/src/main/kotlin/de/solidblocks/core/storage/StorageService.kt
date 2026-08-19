package de.solidblocks.core.storage

import de.solidblocks.cloud.model.services.ServiceEntityReference
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.BlobPath
import de.solidblocks.storage.FilesystemBinaryStorage
import java.io.InputStream
import java.nio.file.Path

/** Stores a service's binary data below `tenants/<tenant>/services/<service>/<store path>`. */
class StorageService(
    private val storage: BinaryStorage,
) {
    constructor(rootPath: Path) : this(FilesystemBinaryStorage(rootPath))

    fun store(
        reference: ServiceEntityReference,
        storePath: String,
        data: ByteArray,
    ) = store(reference, storePath, data.inputStream())

    fun store(
        reference: ServiceEntityReference,
        storePath: String,
        data: InputStream,
    ) {
        storage.write(blobPath(reference, storePath), data)
    }

    fun load(
        reference: ServiceEntityReference,
        storePath: String,
    ): ByteArray? = loadStream(reference, storePath)?.use { it.readBytes() }

    fun loadStream(
        reference: ServiceEntityReference,
        storePath: String,
    ): InputStream? = storage.open(blobPath(reference, storePath))

    private fun blobPath(
        reference: ServiceEntityReference,
        storePath: String,
    ) = BlobPath(
        reference.resourceGroup.tenant.resourceId,
        listOf(reference.resourceId),
        storePath.split('/'),
    )
}
