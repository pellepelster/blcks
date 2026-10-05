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

class SshNioExecutorTest {
    private fun executor() = SshNioExecutor(ThreadUtils.newFixedThreadPool("test-nio", 1))

    @Test
    fun `a task handed over after the shutdown is dropped rather than raised`() {
        val executor = executor()
        val ran = AtomicBoolean()

        executor.shutdownNow()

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

    @Test
    fun `the wrapper sshd would use on its own raises instead`() {
        val plain = NoCloseExecutor(ThreadUtils.newFixedThreadPool("test-nio", 1))
        plain.shutdownNow()

        shouldThrow<IllegalStateException> { plain.execute { } }
            .message shouldContain "Executor has been shut down"
    }

    @Test
    fun `sshd leaves an executor of this kind unwrapped`() {
        val executor = executor()

        ThreadUtils.noClose(executor) shouldBeSameInstanceAs executor
    }

    @Test
    fun `the shutdown takes the pool it wraps with it`() {
        val pool = ThreadUtils.newFixedThreadPool("test-nio", 1)

        SshNioExecutor(pool).shutdownNow()

        pool.isShutdown shouldBe true
    }
}
