package de.solidblocks.cloud.model.tenants

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

@Suppress("ktlint:standard:enum-entry-name-case")
enum class TenantStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),

    pending(StatusTone.pending),

    working(StatusTone.working),

    idle(StatusTone.ok),
    error(StatusTone.error),
}
