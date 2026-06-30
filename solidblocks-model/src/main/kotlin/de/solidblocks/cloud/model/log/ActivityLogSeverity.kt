package de.solidblocks.cloud.model.log

// Entry names are persisted verbatim (severity.toString() / valueOf), so they keep their original casing.
@Suppress("ktlint:standard:enum-entry-name-case")
enum class ActivityLogSeverity {
    info,
    warning,
    error,
}
