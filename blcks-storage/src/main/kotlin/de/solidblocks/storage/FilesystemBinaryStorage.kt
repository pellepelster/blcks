package de.solidblocks.storage

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.streams.asSequence

/**
 * Stores blobs as plain files below [rootPath]. Writes stream into `<root>/tmp` and are moved
 * into place atomically; directories left empty by deletes are pruned.
 */
class FilesystemBinaryStorage(
    private val rootPath: Path,
) : BinaryStorage {
    private val tmpDir = rootPath.resolve("tmp")

    override fun write(
        path: BlobPath,
        content: InputStream,
    ): BlobInfo = write(path) { output -> content.use { it.copyTo(output) } }

    override fun write(
        path: BlobPath,
        content: (OutputStream) -> Unit,
    ): BlobInfo {
        val target = resolve(path)
        Files.createDirectories(target.parent)
        Files.createDirectories(tmpDir)

        val staged = tmpDir.resolve(UUID.randomUUID().toString())
        try {
            Files.newOutputStream(staged).use { content(it) }
        } catch (e: Throwable) {
            // a half-written blob is never published, and the staged file does not outlive the
            // failure - so a producer that throws needs no cleanup of its own
            Files.deleteIfExists(staged)
            throw e
        }
        Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)

        return info(target)
    }

    override fun open(path: BlobPath): InputStream? {
        val file = resolve(path)
        if (!file.isRegularFile()) return null
        return Files.newInputStream(file)
    }

    override fun stat(path: BlobPath): BlobInfo? {
        val file = resolve(path)
        if (!file.isRegularFile()) return null
        return info(file)
    }

    override fun delete(path: BlobPath) {
        val file = resolve(path)
        Files.deleteIfExists(file)
        pruneEmptyParents(file.parent)
    }

    override fun deleteTree(path: BlobPath) {
        val dir = resolve(path)
        if (dir.exists()) {
            Files.walk(dir).use { stream ->
                stream
                    .asSequence()
                    .toList()
                    .asReversed()
                    .forEach { Files.deleteIfExists(it) }
            }
        }
        pruneEmptyParents(dir.parent)
    }

    override fun list(prefix: BlobPath): List<BlobListEntry> {
        val dir = resolve(prefix)
        if (!dir.exists()) return emptyList()

        return Files
            .walk(dir)
            .use { stream ->
                stream
                    .asSequence()
                    .filter { it.isRegularFile() }
                    .map { file ->
                        BlobListEntry(
                            segments = dir.relativize(file).map { it.toString() },
                            size = Files.size(file),
                            lastModified = Files.getLastModifiedTime(file).toInstant(),
                        )
                    }.toList()
            }.sortedBy { it.path }
    }

    // BlobPath validates its components, so a plain fold cannot escape the root
    private fun resolve(path: BlobPath): Path = path.components.fold(rootPath) { current, component -> current.resolve(component) }

    private fun info(file: Path) = BlobInfo(Files.size(file), Files.getLastModifiedTime(file).toInstant())

    private fun pruneEmptyParents(from: Path?) {
        var current = from
        while (current != null && current != rootPath && current.startsWith(rootPath)) {
            if (!current.exists() || Files.list(current).use { it.findAny().isPresent }) return
            Files.deleteIfExists(current)
            current = current.parent
        }
    }
}
