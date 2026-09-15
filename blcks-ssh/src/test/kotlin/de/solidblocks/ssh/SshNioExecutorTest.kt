package de.solidblocks.ssh

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.apache.sshd.common.util.threads.NoCloseExecutor
import org.apache.sshd.common.util.threads.ThreadUtils
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What the jdk does to the executor of a channel group that is closing: it goes on handing over
 * the completions of reads it had already given the kernel, after the group shut the executor
 * down.
 */
class SshNioExecutorTest {
    private fun executor() = SshNioExecutor(ThreadUtils.newFixedThreadPool("test-nio", 1))

    @Test
    fun `a task handed over after the shutdown is dropped rather than raised`() {
        val executor = executor()
        val ran = AtomicBoolean()

        executor.shutdownNow()

        // NoCloseExecutor answers this with `IllegalStateException: Executor has been shut down`,
        // on the thread the jdk dispatches from, which is nobody's to catch
        executor.execute { ran.set(true) }

        ran.get() shouldBe false
    }

    @Test
    fun `a task handed over before the shutdown still runs`() {
        val executor = executor()
        val ran = CountDownLatch(1)

        executor.execute { ran.countDown() }

        ran.await(5, TimeUnit.SECONDS) shouldBe true
        executor.shutdownNow()
    }

    /**
     * What this wrapper is for, stated as the library behaviour it stands in front of. A change
     * here is a change of the reason the wrapper exists.
     */
    @Test
    fun `the wrapper sshd would use on its own raises instead`() {
        val plain = NoCloseExecutor(ThreadUtils.newFixedThreadPool("test-nio", 1))
        plain.shutdownNow()

        shouldThrow<IllegalStateException> { plain.execute { } }
            .message shouldContain "Executor has been shut down"
    }

    /**
     * sshd builds the channel group over `ThreadUtils.noClose(...)` of the executor it was given.
     * That call hands a [NoCloseExecutor] straight back rather than wrapping it again, which is
     * what puts this wrapper in the group's path; wrapped again, the group would dispatch on an
     * instance of sshd's own and the drop above would never be reached.
     */
    @Test
    fun `sshd leaves an executor of this kind unwrapped`() {
        val executor = executor()

        ThreadUtils.noClose(executor) shouldBeSameInstanceAs executor
    }

    /**
     * The pool is this wrapper's own, so it has to go with it - [NoCloseExecutor] on its own
     * leaves it running and the threads of every client ever opened stay behind.
     */
    @Test
    fun `the shutdown takes the pool it wraps with it`() {
        val pool = ThreadUtils.newFixedThreadPool("test-nio", 1)

        SshNioExecutor(pool).shutdownNow()

        pool.isShutdown shouldBe true
    }
}
