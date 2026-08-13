package de.solidblocks.cloud.backend.utils

import de.solidblocks.cloud.model.entities.EntityId
import java.time.Duration
import java.time.Instant
import kotlin.math.pow

data class BackoffStatus(
    val retry: Long,
    val waitUntil: Instant,
)

val backOffs = mutableMapOf<EntityId, BackoffStatus>()
val maxBackOff = Duration.ofMinutes(5)

fun backoffExpired(id: EntityId) =
    backOffs[id]?.let {
        Instant.now() > it.waitUntil
    } ?: true

fun backoffFailed(id: EntityId) {
    val now = Instant.now()
    val currentRetry = backOffs[id]?.retry ?: 2

    val durationToAdd = Duration.ofSeconds(2.toDouble().pow(currentRetry.toDouble()).toLong())
    if (durationToAdd < maxBackOff) {
        backOffs[id] = BackoffStatus(currentRetry + 1, now.plus(durationToAdd))
    } else {
        backOffs[id] = BackoffStatus(currentRetry + 1, now.plus(maxBackOff))
    }
}

fun backoffRemove(id: EntityId) = backOffs.remove(id)
