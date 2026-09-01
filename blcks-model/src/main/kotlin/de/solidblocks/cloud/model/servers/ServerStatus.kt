package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

/**
 * Written by both `ServerDiffJob` and `ServerApplyJob` - the two share one vocabulary per entity.
 *
 * Entry names are persisted verbatim and go over the API as-is, so they keep their lowercase casing.
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class ServerStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),

    /** The diff found changes that have not been applied yet. */
    pending(StatusTone.pending),

    /** An apply is running right now. */
    working(StatusTone.working),

    /**
     * The diff found nothing to do, or an apply just finished. Says only that no work is going on -
     * whether the machine answers is its health. Tone `ok` still, which is what a deployment
     * gating on its server reads as "reconciled".
     */
    idle(StatusTone.ok),
    error(StatusTone.error),
}
