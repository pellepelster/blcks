package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

// Entry names are persisted verbatim and go over the API as-is, so they keep their lowercase casing.
@Suppress("ktlint:standard:enum-entry-name-case")
enum class DeploymentStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),

    /** The diff found changes that have not been applied yet. */
    pending(StatusTone.pending),

    /** An apply is running right now. */
    working(StatusTone.working),

    /**
     * The server this deployment runs on has not reconciled yet, so no job of the deployment can
     * start. A serverless type never reads it, because it gates on no parent.
     */
    waiting(StatusTone.waiting),

    /**
     * The diff found nothing to do, or an apply just finished. Says only that no work is going on -
     * whether what was rolled out answers is the deployment's health. Tone `ok` still, which is
     * what a job gating on its parent reads as "reconciled".
     */
    idle(StatusTone.ok),
    error(StatusTone.error),
    ;

    companion object {
        /**
         * Statuses that still count a deployment as occupying its service/environment slot. A
         * `waiting` deployment holds its slot too: the rollout is only blocked, not over.
         */
        val IN_PROGRESS = setOf(pending, working, waiting)
    }
}
