package de.solidblocks.cloud.backend.log

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.model.log.ActivityLogSeverity

/**
 * An entry other entries hang under, handed to the block of [ActivityLogService.scope]. Its [id] is
 * a plain identifier, so an operation that continues in a background job can carry it along (see
 * `Constants.JOB_DATA_ACTIVITY_LOG_ID_KEY`) and keep logging into the same tree.
 */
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
