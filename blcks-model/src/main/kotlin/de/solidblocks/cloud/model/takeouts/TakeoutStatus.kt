package de.solidblocks.cloud.model.takeouts

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

@Suppress("ktlint:standard:enum-entry-name-case")
enum class TakeoutStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),
    created(StatusTone.pending),
    running(StatusTone.working),
    finished(StatusTone.ok),
    failed(StatusTone.error),

    expired(StatusTone.unknown),
    ;

    companion object {
        val PENDING = setOf(created, running)
    }
}
