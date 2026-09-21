package de.solidblocks.cloud.controller.utils

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

private val logger = KotlinLogging.logger {}

/**
 * Runs [block] once the transaction of the caller commits, or at once when there is none to wait
 * for. [what] names the work in the log line a failure writes, as in "reconciling caddy".
 *
 * For work that reads what the transaction wrote, or that derives something from it: the rows must
 * be there for everyone else before it runs.
 *
 * Both flags are read, and they are not the same question. A transaction can be active while its
 * synchronizations are already gone: that is where an `afterCompletion` callback runs, after
 * spring took the synchronizations away and before it clears the transaction itself. There is no
 * commit left to wait for there, and registering another synchronization throws "Transaction
 * synchronization is not active", so the block runs at once instead. That is what lets a rollback
 * compensation schedule jobs - see `DeploymentService.create`.
 *
 * [block] must not throw out of here: the transaction is committed by then, so an exception would
 * report an operation that succeeded as failed. A failure is logged and dropped.
 */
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
