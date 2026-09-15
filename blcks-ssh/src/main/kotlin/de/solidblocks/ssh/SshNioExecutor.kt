package de.solidblocks.ssh

import org.apache.sshd.common.Factory
import org.apache.sshd.common.util.threads.CloseableExecutorService
import org.apache.sshd.common.util.threads.NoCloseExecutor
import org.apache.sshd.common.util.threads.ThreadUtils

/**
 * The executor the nio channel group of one [SSHClient] runs on.
 *
 * sshd builds that group over `ThreadUtils.noClose(...)` of the executor its io service factory was
 * given, and `noClose` hands a [NoCloseExecutor] straight back instead of wrapping it again, so an
 * instance of this class is what the group dispatches on.
 *
 * Closing a client shuts its group down with `shutdownNow`, and the jdk goes on handing over the
 * completions of reads it had already given the kernel. [NoCloseExecutor.execute] answers those
 * with `IllegalStateException: Executor has been shut down`, raised on a thread nobody waits on:
 * only the default handler reports it, and a test run counts it as the failure of whatever test
 * was running at the time. The session is gone and its channel with it, so a completion has
 * nothing left to reach - it is dropped rather than raised.
 */
internal class SshNioExecutor(
    delegate: CloseableExecutorService,
) : NoCloseExecutor(delegate) {
    override fun execute(command: Runnable) {
        if (isShutdown) return
        super.execute(command)
    }

    /**
     * [NoCloseExecutor] leaves the pool it wraps running, which is what it is for - but this pool
     * belongs to one client and nothing else, so it goes when the client does. Without this the
     * threads of every client ever opened stay behind.
     */
    override fun shutdown() {
        super.shutdown()
        executor.shutdown()
    }

    override fun shutdownNow(): MutableList<Runnable> {
        super.shutdownNow()
        return executor.shutdownNow()
    }

    /** One pool per io service, the way sshd's own default builds them. */
    companion object : Factory<CloseableExecutorService> {
        override fun create(): CloseableExecutorService = SshNioExecutor(ThreadUtils.newFixedThreadPool(POOL_NAME, poolSize()))

        /** Named for the threads it starts, which [SSHClientTest] counts. */
        private const val POOL_NAME = "sshd-nio"

        private fun poolSize() = Runtime.getRuntime().availableProcessors()
    }
}
