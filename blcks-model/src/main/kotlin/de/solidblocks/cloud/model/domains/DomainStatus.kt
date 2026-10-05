package de.solidblocks.cloud.model.domains

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

@Suppress("ktlint:standard:enum-entry-name-case")
enum class DomainStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),

    idle(StatusTone.ok),

    error(StatusTone.error),

    missing(StatusTone.error),

    mismatch(StatusTone.error),
}
