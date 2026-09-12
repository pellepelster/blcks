package de.solidblocks.cloud.controller.jobs

/**
 * Whether an entity whose resources are gone may be recorded as removed; what
 * [BaseResourceGroupDestroyJob.holdAfterDestroy] and `ServiceManager.deletionHold` answer.
 *
 * One flat [Hold] on purpose: the job treats "could not confirm" and "confirmed missing" alike.
 */
sealed interface DeletionDecision {
    /** Nothing keeps the entity from being recorded as removed. */
    data object Proceed : DeletionDecision

    /**
     * The entity stays as it is. [reason] is logged, written to the activity log and fails the
     * run, which asks again on its next run.
     */
    data class Hold(
        val reason: String,
    ) : DeletionDecision
}
