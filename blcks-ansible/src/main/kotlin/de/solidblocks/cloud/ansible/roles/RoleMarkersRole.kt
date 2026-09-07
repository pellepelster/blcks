package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Writes the markers of the roles this run applied, and removes the markers of roles it no longer
 * applies. Applied last, so the markers only appear on a machine every role before them ran on
 * cleanly - see [RoleMarkers].
 *
 * [markers] travels as one json object because a role var is a string; the role parses it.
 *
 * [absent] removes the whole scope instead, as the last role of a run that took the roles off the
 * machine: the markers are then what a later diff would read as "still applied", and they go only
 * once every removal before them went through.
 */
data class RoleMarkersRole(
    val scope: String,
    val markers: Map<String, String>,
    val absent: Boolean = false,
) : TypedRole {
    init {
        RoleMarkers.dir(scope)
    }

    override val name = "blcks.cloud.role_markers"

    /**
     * It writes files under a path it is given and reads nothing off the machine. It is applied on
     * every run, so a role that gathered here would gather for every run there is - and a run of
     * roles that all need no facts is exactly the short one worth keeping short.
     */
    override val gathersFacts = false

    override val vars: Map<String, String> =
        mapOf(
            "role_markers_scope" to scope,
            "role_markers" to Json.encodeToString(markers),
            "role_markers_state" to if (absent) "absent" else "present",
        )
}
