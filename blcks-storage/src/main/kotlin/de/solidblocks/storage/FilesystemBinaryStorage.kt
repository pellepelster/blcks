package de.solidblocks.storage

import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.streams.asSequence

/**
 * Passes writes through and turns [close] into a flush, so a producer closing the stream it
 * was handed cannot close the [java.nio.channels.FileChannel] underneath before the written
 * data has been forced to disk.
 */
private class NonClosingOutputStream(
    private val delegate: OutputStream,
) : OutputStream() {
    override fun write(byte: Int) = delegate.write(byte)

    override fun write(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ) = delegate.write(buffer, offset, length)

    override fun flush() = delegate.flush()

    override fun close() = delegate.flush()
}

/** Reads at most [remaining] bytes of [delegate], so a range never runs past its end. */
private class LimitedInputStream(
    private val delegate: InputStream,
    private var remaining: Long,
) : InputStream() {
    override fun read(): Int {
        if (remaining <= 0) return -1
        val read = delegate.read()
        if (read >= 0) remaining--
        return read
    }

    override fun read(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        // the InputStream contract: a zero length read returns 0, even at the end
        if (length == 0) return 0
        if (remaining <= 0) return -1
        val read = delegate.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (read > 0) remaining -= read
        return read
    }

    override fun available() = minOf(delegate.available().toLong(), remaining).toInt()

    override fun close() = delegate.close()
}

/**
 * Stores blobs as plain files below [rootPath]. Writes stream into
 * `<root>/tenants/[BlobPath.STAGING_DIRECTORY]` and are moved into place atomically;
 * directories left empty by deletes are pruned. Staging below `tenants/` rather than below
 * the root keeps the move within the tenant data's own filesystem - a deployment mounts the
 * tenant tree, not necessarily the root (see `environments/modules/ansible/site.yml`), and an
 * atomic rename cannot cross a mount. [BlobPath] rejects the staging directory's name as a
 * tenant, so a staged file left behind by a crash sits there unaddressable until an operator
 * removes it.
 *
 * Reads race deletes gracefully: a blob deleted between existence check and open reads as
 * absent, the same answer the check itself would have given a moment later.
 *
 * A [write] that returned is durable: the staged file's data is fsynced before the rename and
 * the target directory after it, so a power loss cannot lose a blob whose database row made it
 * to disk. The fsyncs cost a write some latency, which is fine where this sits - writes are
 * uploads and archive exports, not a hot path.
 */
class FilesystemBinaryStorage(
    private val rootPath: Path,
) : BinaryStorage {
    private val tmpDir = rootPath.resolve(BlobPath.TENANTS_DIRECTORY).resolve(BlobPath.STAGING_DIRECTORY)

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
            FileChannel.open(staged, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW).use { channel ->
                val output = Channels.newOutputStream(channel)
                // shielded: a producer closing the stream it was handed (a zip writer's own
                // .use, say) must not close the channel before the data is forced to disk
                content(NonClosingOutputStream(output))
                output.flush()
                channel.force(true)
            }
        } catch (e: Throwable) {
            // a half-written blob is never published, and the staged file does not outlive the
            // failure - so a producer that throws needs no cleanup of its own
            Files.deleteIfExists(staged)
            throw e
        }
        try {
            moveIntoPlace(staged, target)
        } catch (e: Throwable) {
            // the staged file is addressable by nothing once the move it was written for gave
            // up, so a failing move leaves no more behind than a failing producer does
            Files.deleteIfExists(staged)
            throw e
        }
        // the rename is only durable once the directory holding the new entry is - without
        // this, a power loss can undo a move whose write() already returned
        fsyncDirectory(target.parent)

        return info(target)
    }

    override fun open(path: BlobPath): InputStream? {
        val file = resolve(path)
        if (!file.isRegularFile()) return null
        return try {
            Files.newInputStream(file)
        } catch (_: NoSuchFileException) {
            // deleted between the check and the open; absent either way
            null
        }
    }

    override fun openRange(
        path: BlobPath,
        offset: Long,
        length: Long,
    ): InputStream? {
        require(offset >= 0) { "offset must not be negative, was $offset" }
        require(length >= 0) { "length must not be negative, was $length" }

        val file = resolve(path)
        if (!file.isRegularFile()) return null

        return try {
            val size = Files.size(file)
            val start = minOf(offset, size)
            // seek rather than skip: the file is opened at the offset, so a resumed download of a
            // large blob does not read everything before it
            val channel = Files.newByteChannel(file).position(start)
            LimitedInputStream(Channels.newInputStream(channel), minOf(length, size - start))
        } catch (_: NoSuchFileException) {
            null
        }
    }

    override fun stat(path: BlobPath): BlobInfo? {
        val file = resolve(path)
        if (!file.isRegularFile()) return null
        return try {
            info(file)
        } catch (_: NoSuchFileException) {
            null
        }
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
                    .forEach {
                        try {
                            Files.deleteIfExists(it)
                        } catch (_: DirectoryNotEmptyException) {
                            // something was written into it mid delete; what survives is for the
                            // caller to find with [list], not a failure of the deletes that worked
                        }
                    }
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
                    .mapNotNull { file ->
                        try {
                            BlobListEntry(
                                segments = dir.relativize(file).map { it.toString() },
                                size = Files.size(file),
                                lastModified = Files.getLastModifiedTime(file).toInstant(),
                            )
                        } catch (_: NoSuchFileException) {
                            // deleted mid walk; a listing taken a moment later would not have it
                            null
                        }
                    }.toList()
            }.sortedBy { it.path }
    }

    // BlobPath validates its components, so a plain fold cannot escape the root
    private fun resolve(path: BlobPath): Path = path.components.fold(rootPath) { current, component -> current.resolve(component) }

    private fun moveIntoPlace(
        staged: Path,
        target: Path,
    ) {
        try {
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: NoSuchFileException) {
            // a concurrent delete pruned the freshly created parent before the move landed;
            // recreate it and finish - the write happened after the delete, so it wins
            Files.createDirectories(target.parent)
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /**
     * Fsyncs a directory, making the entries it holds durable. Opening a directory for read
     * and forcing it is how this is done on Linux, which is what blcks deploys on; a failure
     * fails the write, because returning without durability would be lying about it.
     */
    private fun fsyncDirectory(dir: Path) {
        FileChannel.open(dir, StandardOpenOption.READ).use { it.force(true) }
    }

    private fun info(file: Path) = BlobInfo(Files.size(file), Files.getLastModifiedTime(file).toInstant())

    private fun pruneEmptyParents(from: Path?) {
        var current = from
        while (current != null && current != rootPath && current.startsWith(rootPath)) {
            if (!current.exists() || Files.list(current).use { it.findAny().isPresent }) return
            try {
                Files.deleteIfExists(current)
            } catch (_: DirectoryNotEmptyException) {
                // a concurrent write landed a file after the emptiness check; the directory is
                // in use again, so there is nothing left to prune
                return
            }
            current = current.parent
        }
    }
}
