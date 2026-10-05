package de.solidblocks.ssh

import org.apache.sshd.common.Factory
import org.apache.sshd.common.util.threads.CloseableExecutorService
import org.apache.sshd.common.util.threads.NoCloseExecutor
import org.apache.sshd.common.util.threads.ThreadUtils

internal class SshNioExecutor(
    delegate: CloseableExecutorService,
) : NoCloseExecutor(delegate) {
    override fun execute(command: Runnable) {
        if (isShutdown) return
        super.execute(command)
    }

    override fun shutdown() {
        super.shutdown()
        executor.shutdown()
    }

    override fun shutdownNow(): MutableList<Runnable> {
        super.shutdownNow()
        return executor.shutdownNow()
    }

    companion object : Factory<CloseableExecutorService> {
        override fun create(): CloseableExecutorService = SshNioExecutor(ThreadUtils.newFixedThreadPool(POOL_NAME, poolSize()))

        private const val POOL_NAME = "sshd-nio"

        private fun poolSize() = Runtime.getRuntime().availableProcessors()
    }
}
