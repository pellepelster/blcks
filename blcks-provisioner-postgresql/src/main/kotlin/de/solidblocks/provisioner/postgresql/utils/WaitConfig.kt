package de.solidblocks.provisioner.postgresql.utils

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class WaitConfig(
    val maxIterations: Int = 60,
    val wait: Duration = 5.seconds,
)

/**
 * Retries [callback] until it succeeds, and answers its last attempt either way. A cluster that
 * was only just installed refuses connections for as long as it takes to start, and that is not
 * a failure of the resource being applied - so the first error is not the answer.
 */
suspend fun <T> WaitConfig.waitForResult(
    logWaitCallback: (() -> Unit)? = null,
    callback: suspend () -> Result<T>,
): Result<T> {
    var last: Result<T> = Error("nothing was attempted")

    repeat(maxIterations) { iteration ->
        last = callback()
        if (last is Success<T>) {
            return last
        }

        if (iteration < maxIterations - 1) {
            logWaitCallback?.invoke()
            delay(wait)
        }
    }

    return last
}
