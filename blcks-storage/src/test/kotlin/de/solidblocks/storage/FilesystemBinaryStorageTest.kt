package de.solidblocks.storage

import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.streams.asSequence

class FilesystemBinaryStorageTest {
    @TempDir
    lateinit var rootPath: Path

    private lateinit var storage: FilesystemBinaryStorage

    private val stagingDir get() = rootPath.resolve("tenants").resolve(".tmp")

    @BeforeEach
    fun createStorage() {
        storage = FilesystemBinaryStorage(rootPath)
    }

    private fun path(
        tenant: String = "tenant1",
        service: String = "service1",
        vararg segments: String,
    ) = BlobPath(TenantResourceId(tenant), listOf(ServiceResourceId(service)), segments.toList())

    @Test
    fun `writing through a sink stores what the producer pushed`() {
        val info = storage.write(path(segments = arrayOf("data", "archive.zip"))) { it.write("pushed".toByteArray()) }

        info.size shouldBe 6L
        rootPath
            .resolve("tenants/tenant1/services/service1/data/archive.zip")
            .toFile()
            .readText() shouldBe "pushed"
    }

    /**
     * Producers wrap the sink in their own closeable (a zip stream, a digest stream) and close
     * it, which must not close the channel before the data is forced to disk - the write still
     * has to fsync and publish after the producer is done.
     */
    @Test
    fun `a producer closing the stream it was handed does not break the write`() {
        val path = path(segments = arrayOf("data", "archive.zip"))

        val info =
            storage.write(path) { output ->
                output.bufferedWriter().use { it.write("closed by the producer") }
            }

        info.size shouldBe 22L
        storage.open(path)!!.use { String(it.readBytes()) } shouldBe "closed by the producer"
    }

    /** A producer that fails halfway must not leave a partial blob for a reader to find. */
    @Test
    fun `a sink producer that throws leaves no blob and no staged file behind`() {
        val target = path(segments = arrayOf("data", "archive.zip"))

        runCatching {
            storage.write(target) {
                it.write("partial".toByteArray())
                throw IllegalStateException("producer failed")
            }
        }

        storage.stat(target).shouldBeNull()
        Files.list(stagingDir).use { it.findAny().isPresent }.shouldBeFalse()
    }

    @Test
    fun `openRange reads the requested slice`() {
        val path = path(segments = arrayOf("data", "archive.zip"))
        storage.write(path, "0123456789".byteInputStream())

        storage.openRange(path, 3, 4)!!.use { String(it.readBytes()) } shouldBe "3456"
    }

    @Test
    fun `openRange reads to the end when the length reaches past it`() {
        val path = path(segments = arrayOf("data", "archive.zip"))
        storage.write(path, "0123456789".byteInputStream())

        storage.openRange(path, 7, 100)!!.use { String(it.readBytes()) } shouldBe "789"
    }

    @Test
    fun `openRange from the start reads the whole blob`() {
        val path = path(segments = arrayOf("data", "archive.zip"))
        storage.write(path, "0123456789".byteInputStream())

        storage.openRange(path, 0, 10)!!.use { String(it.readBytes()) } shouldBe "0123456789"
    }

    @Test
    fun `openRange at or past the end reads nothing`() {
        val path = path(segments = arrayOf("data", "archive.zip"))
        storage.write(path, "0123456789".byteInputStream())

        storage.openRange(path, 10, 5)!!.use { String(it.readBytes()) } shouldBe ""
    }

    /** The InputStream contract: a zero length read returns 0, even once the range is spent. */
    @Test
    fun `a range stream answers a zero length read with 0 rather than end of stream`() {
        val path = path(segments = arrayOf("data", "archive.zip"))
        storage.write(path, "0123456789".byteInputStream())

        storage.openRange(path, 0, 4)!!.use { stream ->
            stream.readBytes().size shouldBe 4
            stream.read(ByteArray(8), 0, 0) shouldBe 0
            stream.read(ByteArray(8), 0, 8) shouldBe -1
        }
    }

    @Test
    fun `openRange returns null for a missing blob`() {
        storage.openRange(path(segments = arrayOf("data", "missing.zip")), 0, 10).shouldBeNull()
    }

    @Test
    fun `openRange rejects a negative offset or length`() {
        val path = path(segments = arrayOf("data", "archive.zip"))
        storage.write(path, "0123456789".byteInputStream())

        shouldThrow<IllegalArgumentException> { storage.openRange(path, -1, 5) }
        shouldThrow<IllegalArgumentException> { storage.openRange(path, 0, -5) }
    }

    @Test
    fun `write stores the content at the rendered path`() {
        val info = storage.write(path(segments = arrayOf("data", "index.html")), "hello".byteInputStream())

        info.size shouldBe 5L
        rootPath
            .resolve("tenants/tenant1/services/service1/data/index.html")
            .toFile()
            .readText() shouldBe "hello"
    }

    @Test
    fun `open returns the written content`() {
        val blob = path(segments = arrayOf("data.bin"))
        storage.write(blob, byteArrayOf(1, 2, 3).inputStream())

        storage.open(blob).shouldNotBeNull().use { it.readBytes() } shouldBe byteArrayOf(1, 2, 3)
    }

    @Test
    fun `write overwrites an existing blob`() {
        val blob = path(segments = arrayOf("data.bin"))
        storage.write(blob, "first".byteInputStream())
        storage.write(blob, "second".byteInputStream())

        storage.open(blob).shouldNotBeNull().use { String(it.readBytes()) } shouldBe "second"
    }

    @Test
    fun `open and stat return null for a missing blob`() {
        storage.open(path(segments = arrayOf("missing.bin"))).shouldBeNull()
        storage.stat(path(segments = arrayOf("missing.bin"))).shouldBeNull()
    }

    @Test
    fun `stat reports the size of a written blob`() {
        storage.write(path(segments = arrayOf("data.bin")), "12345".byteInputStream())

        storage.stat(path(segments = arrayOf("data.bin"))).shouldNotBeNull().size shouldBe 5L
    }

    @Test
    fun `tenants are separated on disk`() {
        storage.write(path(tenant = "tenant1", segments = arrayOf("data.bin")), "one".byteInputStream())
        storage.write(path(tenant = "tenant2", segments = arrayOf("data.bin")), "two".byteInputStream())

        storage.open(path(tenant = "tenant1", segments = arrayOf("data.bin"))).shouldNotBeNull().use { String(it.readBytes()) } shouldBe
            "one"
        storage.open(path(tenant = "tenant2", segments = arrayOf("data.bin"))).shouldNotBeNull().use { String(it.readBytes()) } shouldBe
            "two"
    }

    @Test
    fun `delete removes the blob and prunes empty directories`() {
        val blob = path(segments = arrayOf("data", "nested", "file.bin"))
        storage.write(blob, "x".byteInputStream())

        storage.delete(blob)

        storage.open(blob).shouldBeNull()
        rootPath
            .resolve("tenants/tenant1/services/service1/data")
            .toFile()
            .exists()
            .shouldBeFalse()
    }

    @Test
    fun `delete is idempotent`() {
        storage.delete(path(segments = arrayOf("missing.bin")))
    }

    @Test
    fun `deleteTree removes everything below the path`() {
        storage.write(path(segments = arrayOf("data", "a.bin")), "a".byteInputStream())
        storage.write(path(segments = arrayOf("data", "sub", "b.bin")), "b".byteInputStream())

        storage.deleteTree(path(segments = arrayOf("data")))

        storage.open(path(segments = arrayOf("data", "a.bin"))).shouldBeNull()
        storage.open(path(segments = arrayOf("data", "sub", "b.bin"))).shouldBeNull()
    }

    @Test
    fun `deleteTree wipes a whole tenant`() {
        storage.write(path(tenant = "tenant1", segments = arrayOf("data.bin")), "one".byteInputStream())
        storage.write(path(tenant = "tenant2", segments = arrayOf("data.bin")), "two".byteInputStream())

        storage.deleteTree(BlobPath(TenantResourceId("tenant1")))

        rootPath
            .resolve("tenants/tenant1")
            .toFile()
            .exists()
            .shouldBeFalse()
        storage.open(path(tenant = "tenant2", segments = arrayOf("data.bin"))).shouldNotBeNull().close()
    }

    @Test
    fun `list returns blobs relative to the prefix sorted by path`() {
        listOf(listOf("data", "b.txt"), listOf("data", "a.txt"), listOf("data", "sub", "c.txt")).forEach {
            storage.write(path(segments = it.toTypedArray()), "x".byteInputStream())
        }

        val entries = storage.list(path(segments = arrayOf("data")))

        entries.map { it.path } shouldContainExactly listOf("a.txt", "b.txt", "sub/c.txt")
        entries.first().size shouldBe 1L
    }

    @Test
    fun `list returns nothing for a missing prefix`() {
        storage.list(path(segments = arrayOf("missing"))).shouldContainExactly(emptyList())
    }

    @Test
    fun `write leaves no staging files behind`() {
        storage.write(path(segments = arrayOf("data.bin")), "x".byteInputStream())

        val staged = Files.list(stagingDir).use { it.toList() }
        staged.shouldContainExactly(emptyList())
    }

    /**
     * A deployment mounts the tenant tree, not necessarily the root, so a staging directory
     * beside `tenants/` would put the rename across a mount - which an atomic move cannot do.
     */
    @Test
    fun `a write stages below the tenants directory`() {
        var stagedIn: Path? = null
        storage.write(path(segments = arrayOf("data.bin"))) { output ->
            output.write("x".toByteArray())
            stagedIn =
                Files.walk(rootPath).use { paths ->
                    paths
                        .asSequence()
                        .filter { it.isRegularFile() }
                        .map { it.parent }
                        .firstOrNull()
                }
        }

        stagedIn shouldBe stagingDir
    }

    /** A failing move must leave no more behind than a failing producer does. */
    @Test
    fun `a write onto a target that cannot be created leaves no staged file behind`() {
        val blocked = path(segments = arrayOf("data", "archive.zip"))
        // a regular file where the target's parent directory has to go: the write cannot land
        storage.write(path(segments = arrayOf("data")), "in the way".byteInputStream())

        shouldThrow<Exception> { storage.write(blocked, "x".byteInputStream()) }

        Files.list(stagingDir).use { it.findAny().isPresent }.shouldBeFalse()
    }
}
