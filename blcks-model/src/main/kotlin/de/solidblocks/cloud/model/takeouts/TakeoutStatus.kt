package de.solidblocks.cloud.model.takeouts

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

/**
 * Lifecycle of a takeout. Entry names are persisted verbatim (`name`/`valueOf`) and the
 * two pending ones additionally appear in `idx_takeouts_deployment_pending`, so renaming
 * an entry needs a migration alongside.
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class TakeoutStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    created(StatusTone.working),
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
