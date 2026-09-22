package de.solidblocks.cloud.model.services

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

// Entry names are persisted verbatim and go over the API as-is, so they keep their lowercase casing.
@Suppress("ktlint:standard:enum-entry-name-case")
enum class ServiceStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),

    /**
     * The diff found nothing to do - the word every entity uses for this quiet state. Tone `ok`, which
     * a job gating on its parent reads as "reconciled". Stored as `ok` before; the changeset
     * `status-ok-to-idle` renamed the rows.
     */
    idle(StatusTone.ok),
    error(StatusTone.error),
}
