package de.solidblocks.cloud.model.status

// Entry names are persisted verbatim (status.toString() / valueOf), so they keep their original casing.
@Suppress("ktlint:standard:enum-entry-name-case")
enum class EntityStatus {
    ok,
    unknown,
    error,
    applyRunning,
    applyPending,
}
