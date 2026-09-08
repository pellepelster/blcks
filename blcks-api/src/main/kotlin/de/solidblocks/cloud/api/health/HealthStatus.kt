package de.solidblocks.cloud.api.health

// Entry names go over the API and into diffs verbatim, so they keep their lowercase casing.
@Suppress("ktlint:standard:enum-entry-name-case")
public enum class HealthStatus {
    healthy,
    unhealthy,
    unknown,
}
