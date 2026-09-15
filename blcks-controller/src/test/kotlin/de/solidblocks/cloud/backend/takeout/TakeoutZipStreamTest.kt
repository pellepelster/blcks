package de.solidblocks.cloud.backend.takeout

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * The push half of the sink: an entry filled by a producer that writes, which is what a command
 * streaming its output back can do and an [java.io.InputStream] cannot.
 */
class TakeoutZipStreamTest {
    @Test
    fun `stream writes an entry and counts what went into it`() {
        var written = 0L

        val archive =
            archive { zip ->
                written = zip.stream("data/orders.dump") { it.write("hello".toByteArray()) }
            }

        written shouldBe 5L
        entries(archive) shouldBe mapOf("data/orders.dump" to "hello")
    }

    @Test
    fun `a producer that closes the stream it was handed does not close the archive`() {
        val archive =
            archive { zip ->
                zip.stream("data/first") {
                    it.write("one".toByteArray())
                    it.close()
                }
                zip.stream("data/second") { it.write("two".toByteArray()) }
            }

        entries(archive) shouldBe mapOf("data/first" to "one", "data/second" to "two")
    }

    @Test
    fun `an entry stored uncompressed reads back as it was written`() {
        val archive = archive { zip -> zip.stream("data/orders.dump", compress = false) { it.write(PAYLOAD) } }

        entries(archive) shouldBe mapOf("data/orders.dump" to String(PAYLOAD))
    }

    @Test
    fun `the level is put back, so an entry after an uncompressed one compresses again`() {
        val bothStored =
            archive { zip ->
                zip.stream("first", compress = false) { it.write(PAYLOAD) }
                zip.stream("second", compress = false) { it.write(PAYLOAD) }
            }

        val secondCompressed =
            archive { zip ->
                zip.stream("first", compress = false) { it.write(PAYLOAD) }
                zip.stream("second") { it.write(PAYLOAD) }
            }

        secondCompressed.size shouldBeLessThan bothStored.size * 3 / 4
    }

    @Test
    fun `stream refuses an entry name that climbs out of the extraction directory`() {
        shouldThrow<IllegalArgumentException> {
            archive { zip -> zip.stream("data/../../escape") { it.write("x".toByteArray()) } }
        }

        shouldThrow<IllegalArgumentException> {
            archive { zip -> zip.stream("/absolute") { it.write("x".toByteArray()) } }
        }
    }

    /**
     * A backslash is legal in an object key and the key becomes the entry name, so a page that
     * holds one reaches the archive. A tool that extracts on windows reads the backslash as a
     * separator, and the name then climbs the same way `../` does.
     */
    @Test
    fun `stream refuses an entry name that climbs with backslashes`() {
        shouldThrow<IllegalArgumentException> {
            archive { zip -> zip.stream("data/..\\..\\escape") { it.write("x".toByteArray()) } }
        }

        shouldThrow<IllegalArgumentException> {
            archive { zip -> zip.stream("data\\..\\..\\escape") { it.write("x".toByteArray()) } }
        }
    }

    @Test
    fun `stream refuses an entry name that is absolute for windows`() {
        shouldThrow<IllegalArgumentException> {
            archive { zip -> zip.stream("\\\\server\\share\\file") { it.write("x".toByteArray()) } }
        }

        shouldThrow<IllegalArgumentException> {
            archive { zip -> zip.stream("c:\\windows\\file") { it.write("x".toByteArray()) } }
        }
    }

    /** The other three entry kinds share the check, so each one refuses the same name. */
    @Test
    fun `entry and json refuse a climbing name too`() {
        shouldThrow<IllegalArgumentException> {
            archive { zip -> zip.entry("data/..\\..\\escape") { ByteArrayInputStream(ByteArray(0)) } }
        }

        shouldThrow<IllegalArgumentException> {
            archive { zip -> zip.json("data/..\\..\\escape", mapOf("a" to "b")) }
        }
    }

    /** A backslash that climbs nothing is a legal object key, so the entry is written as it is. */
    @Test
    fun `stream keeps a backslash that does not climb`() {
        val archive = archive { zip -> zip.stream("data/odd\\name") { it.write("x".toByteArray()) } }

        entries(archive) shouldBe mapOf("data/odd\\name" to "x")
    }

    private fun archive(block: (TakeoutZipSink) -> Unit): ByteArray =
        ByteArrayOutputStream().let { target ->
            writeTakeoutZip(target) { block(it) }
            target.toByteArray()
        }

    private fun entries(archive: ByteArray): Map<String, String> =
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            val entries = mutableMapOf<String, String>()

            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }

            entries
        }

    companion object {
        /** Repetitive on purpose: what deflate does to it is the point of the level tests. */
        private val PAYLOAD = ByteArray(10_000) { 'x'.code.toByte() }
    }
}
