package de.solidblocks.cloud.backend.log

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.model.log.ActivityLogSeverity

class ActivityLogScope internal constructor(
    private val service: ActivityLogService,
    private val entity: Entity<*>,
    val id: ActivityLogId,
) {
    fun log(
        severity: ActivityLogSeverity,
        message: String,
    ): ActivityLogId = service.log(entity, severity, message, parent = id)

    fun <T> scope(
        message: String,
        block: (ActivityLogScope) -> T,
    ): T = service.scope(entity, message, parent = id, block = block)
}
