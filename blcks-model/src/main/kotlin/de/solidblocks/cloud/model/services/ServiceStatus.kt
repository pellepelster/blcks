package de.solidblocks.cloud.model.services

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

@Suppress("ktlint:standard:enum-entry-name-case")
enum class ServiceStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),

    idle(StatusTone.ok),
    error(StatusTone.error),
}
