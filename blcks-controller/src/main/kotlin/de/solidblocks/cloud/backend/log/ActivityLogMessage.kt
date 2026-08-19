package de.solidblocks.cloud.backend.log

import de.solidblocks.cloud.model.log.ActivityLogSeverity

/** A log entry a caller produced but did not write itself, for another to hang under its own. */
data class ActivityLogMessage(
    val message: String,
    val severity: ActivityLogSeverity = ActivityLogSeverity.info,
)
