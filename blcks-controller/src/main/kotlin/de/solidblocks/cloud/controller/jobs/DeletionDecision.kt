package de.solidblocks.cloud.controller.jobs

sealed interface DeletionDecision {
    data object Proceed : DeletionDecision

    data class Hold(
        val reason: String,
    ) : DeletionDecision
}
