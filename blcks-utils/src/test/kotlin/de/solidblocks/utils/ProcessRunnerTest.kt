package de.solidblocks.utils

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.time.Duration
import java.time.Instant

class ProcessRunnerTest {
    @Test
    fun `captures stdout and a zero exit code`() {
        val result = runProcess(listOf("sh", "-c", "echo hello"), log = {})

        result.exitCode shouldBe 0
        result.stdout.trim() shouldBe "hello"
        result.stderr shouldBe ""
    }

    @Test
    fun `captures stdout and stderr separately`() {
        val result = runProcess(listOf("sh", "-c", "echo out; echo err 1>&2"), log = {})

        result.stdout.trim() shouldBe "out"
        result.stderr.trim() shouldBe "err"
    }

    @Test
    fun `reports a non-zero exit code`() {
        val result = runProcess(listOf("sh", "-c", "exit 3"), log = {})

        result.exitCode shouldBe 3
    }

    @Test
    fun `passes the supplied environment to the process`() {
        val result = runProcess(listOf("sh", "-c", "echo \$FOO"), environment = mapOf("FOO" to "bar"), log = {})

        result.stdout.trim() shouldBe "bar"
    }

    @Test
    fun `runs in the supplied working directory`() {
        val dir = Files.createTempDirectory("blcks-runprocess-").toRealPath().toFile()
        try {
            val result = runProcess(listOf("pwd"), directory = dir, log = {})
            result.stdout.trim() shouldBe dir.path
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `streams each output line to the log callback`() {
        val lines = mutableListOf<String>()
        runProcess(listOf("sh", "-c", "echo one; echo two")) { synchronized(lines) { lines += it } }

        lines shouldContainAll listOf("one", "two")
    }

    @Test
    fun `does not deadlock when a process fills the stderr pipe buffer`() {
        // 200_000 bytes exceed the 64KiB pipe buffer, so reading the streams
        // sequentially instead of concurrently would deadlock here.
        val result = runProcess(listOf("sh", "-c", "head -c 200000 /dev/zero | tr '\\0' 'e' >&2"), log = {})

        result.exitCode shouldBe 0
        result.stderr.trim().length shouldBe 200000
    }

    @Test
    fun `throws when the process exceeds the timeout`() {
        val exception =
            shouldThrow<IllegalStateException> {
                runProcess(listOf("sh", "-c", "sleep 10"), timeoutSeconds = 1, log = {})
            }
        exception.message shouldContain "timed out"
    }

    /**
     * A cancelled run is killed where it stands rather than waited out: an `ansible-playbook` runs
     * for minutes and the job driving it is drained in seconds.
     */
    @Test
    fun `kills a cancelled process instead of waiting for its timeout`() {
        val started = Instant.now()

        shouldThrow<ProcessCancelledException> {
            runProcess(listOf("sh", "-c", "sleep 60"), timeoutSeconds = 60, log = {}, isCancelled = { true })
        }

        // well inside both the sleep and the timeout, so neither of them is what ended it
        Duration.between(started, Instant.now()) shouldBeLessThan Duration.ofSeconds(10)
    }

    @Test
    fun `runs to the end while it is not cancelled`() {
        val result = runProcess(listOf("sh", "-c", "echo done"), log = {}, isCancelled = { false })

        result.exitCode shouldBe 0
        result.stdout.trim() shouldBe "done"
    }
}
