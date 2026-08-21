package de.solidblocks.provisioner.hetzner.utils

import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class WaitConfig(
    val maxIterations: Int = 10,
    val wait: Duration = 2.seconds,
)

suspend fun WaitConfig.waitForCondition(
    logWaitCallback: (() -> Unit)? = null,
    callback: suspend () -> Boolean,
): Boolean {
    repeat(this.maxIterations) {
        val result = callback()
        if (result) {
            return true
        }

        if (logWaitCallback != null) {
            logWaitCallback()
        }

        delay(this.wait)
    }
    return false
}
