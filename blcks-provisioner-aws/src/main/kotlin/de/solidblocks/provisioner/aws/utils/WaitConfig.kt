package de.solidblocks.provisioner.aws.utils

import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class WaitConfig(
    val maxIterations: Int = 10,
    val wait: Duration = 2.seconds,
)

/**
 * Long enough for a streak of answers to form even when S3 flaps in between - a run of
 * consecutive answers is out of reach in a handful of iterations, and the wait ends on the
 * answer rather than on the budget.
 */
val DEFAULT_WAIT = WaitConfig(60, 2.seconds)

/**
 * Waits until [callback] answered [consecutiveCount] times in a row, and returns its last answer.
 * S3 answers for a bucket it has only just created inconsistently - a lookup right after the
 * create can find it, the next one not - so a single hit is not yet proof the bucket is there.
 * Null when the answers never lined up within [WaitConfig.maxIterations].
 */
suspend fun <T> WaitConfig.waitForConsecutive(
    consecutiveCount: Int = 1,
    logWaitCallback: (() -> Unit)? = null,
    callback: suspend () -> T?,
): T? {
    var streak = 0
    var lastResult: T? = null

    repeat(maxIterations) {
        val result = callback()

        if (result != null) {
            streak++
            lastResult = result
            if (streak >= consecutiveCount) {
                return lastResult
            }
        } else {
            streak = 0
            lastResult = null
        }

        logWaitCallback?.invoke()
        delay(wait)
    }

    return null
}

/**
 * The mirror of [waitForConsecutive] for something going away: waits until [callback] came up
 * empty [consecutiveCount] times in a row. Deletion is eventually consistent the same way a
 * create is, and waiting for the resource to keep answering would wait for the opposite of what
 * a destroy is after.
 */
suspend fun <T> WaitConfig.waitForAbsence(
    consecutiveCount: Int = 1,
    logWaitCallback: (() -> Unit)? = null,
    callback: suspend () -> T?,
): Boolean {
    var streak = 0

    repeat(maxIterations) {
        if (callback() == null) {
            streak++
            if (streak >= consecutiveCount) {
                return true
            }
        } else {
            streak = 0
        }

        logWaitCallback?.invoke()
        delay(wait)
    }

    return false
}
