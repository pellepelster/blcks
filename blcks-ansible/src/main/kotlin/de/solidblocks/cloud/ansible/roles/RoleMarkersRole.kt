package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Writes the markers of the roles this run applied, and removes the markers of roles it no longer
 * applies. Applied last, so the markers only appear on a machine every role before them ran on
 * cleanly - see [RoleMarkers].
 *
 * [markers] travels as one json object because a role var is a string; the role parses it.
 */
data class RoleMarkersRole(
    val scope: String,
    val markers: Map<String, String>,
) : TypedRole {
    init {
        RoleMarkers.dir(scope)
    }

    override val name = "blcks.cloud.role_markers"

    override val vars: Map<String, String> =
        mapOf(
            "role_markers_scope" to scope,
            "role_markers" to Json.encodeToString(markers),
        )
}
