package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

@Suppress("ktlint:standard:enum-entry-name-case")
enum class DeploymentStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),

    pending(StatusTone.pending),

    working(StatusTone.working),

    waiting(StatusTone.waiting),

    idle(StatusTone.ok),
    error(StatusTone.error),
    ;

    companion object {
        val IN_PROGRESS = setOf(pending, working, waiting)
    }
}
