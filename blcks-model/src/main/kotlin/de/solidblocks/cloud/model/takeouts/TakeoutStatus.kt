package de.solidblocks.cloud.model.takeouts

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

/**
 * Lifecycle of a takeout, stored in `entity_status` like every other status. Entry names are stored
 * verbatim, so renaming one needs a migration. The `takeouts.pending` column carries what the two
 * pending ones mean as well, because `idx_takeouts_deployment_pending` needs a column to index.
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class TakeoutStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    /** No status row - a takeout whose own is missing, which its create writes in the same transaction. */
    unknown(StatusTone.unknown),
    created(StatusTone.pending),
    running(StatusTone.working),
    finished(StatusTone.ok),
    failed(StatusTone.error),

    /** Kept past its retention window: the row survives as a record, the file is gone. */
    expired(StatusTone.unknown),
    ;

    companion object {
        /** Statuses that still occupy a deployment's single takeout slot. */
        val PENDING = setOf(created, running)
    }
}
