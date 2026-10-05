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
