package de.solidblocks.cloud.api.endpoint

// Entry names go over the API and into diffs verbatim, so they keep their lowercase casing.
@Suppress("ktlint:standard:enum-entry-name-case")
enum class EndpointType {
    server_public,
    server_private,
    loadbalancer_public,
}
