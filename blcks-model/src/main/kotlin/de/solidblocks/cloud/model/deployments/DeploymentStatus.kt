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
    ok(StatusTone.ok),
    error(StatusTone.error),
    ;

    companion object {
        /** Statuses that still count a deployment as occupying its service/environment slot. */
        val IN_PROGRESS = setOf(pending, working)
    }
}
