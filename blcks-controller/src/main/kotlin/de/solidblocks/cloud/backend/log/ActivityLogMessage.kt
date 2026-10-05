package de.solidblocks.cloud.backend.log

import de.solidblocks.cloud.model.log.ActivityLogSeverity

data class ActivityLogMessage(
    val message: String,
    val severity: ActivityLogSeverity = ActivityLogSeverity.info,
)
