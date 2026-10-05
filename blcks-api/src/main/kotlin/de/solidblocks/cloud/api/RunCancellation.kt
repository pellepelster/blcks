package de.solidblocks.cloud.api

fun interface RunCancellation {
    fun isCancelled(): Boolean
}
