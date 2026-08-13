package de.solidblocks.cloud.model.takeouts

/**
 * Lifecycle of a takeout. Entry names are persisted verbatim (`name`/`valueOf`) and the
 * two pending ones additionally appear in `idx_takeouts_deployment_pending`, so renaming
 * an entry needs a migration alongside.
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class TakeoutStatus {
    created,
    running,
    finished,
    failed,

    /** Kept past its retention window: the row survives as a record, the file is gone. */
    expired,
    ;

    companion object {
        /** Statuses that still occupy a deployment's single takeout slot. */
        val PENDING = setOf(created, running)
    }
}
