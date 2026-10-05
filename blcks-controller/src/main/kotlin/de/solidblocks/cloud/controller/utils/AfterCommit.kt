package de.solidblocks.cloud.controller.utils

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

private val logger = KotlinLogging.logger {}

fun afterCommitOrNow(
    what: String,
    block: () -> Unit,
) {
    if (!TransactionSynchronizationManager.isActualTransactionActive() ||
        !TransactionSynchronizationManager.isSynchronizationActive()
    ) {
        block()
        return
    }

    TransactionSynchronizationManager.registerSynchronization(
        object : TransactionSynchronization {
            override fun afterCommit() {
                runCatching(block).onFailure { logger.error(it) { "$what after commit failed" } }
            }
        },
    )
}
