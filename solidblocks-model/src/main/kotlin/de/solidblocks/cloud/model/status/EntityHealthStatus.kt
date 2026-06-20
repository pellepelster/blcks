package de.solidblocks.cloud.model.status

// Entry names are persisted verbatim (status.toString() / valueOf), so they stay lowercase.
@Suppress("ktlint:standard:enum-entry-name-case")
enum class EntityHealthStatus {
    healthy,
    unhealthy,
    unknown,
}
