package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class RoleMarkersRole(
    val scope: String,
    val markers: Map<String, String>,
    val absent: Boolean = false,
) : TypedRole {
    init {
        RoleMarkers.dir(scope)
    }

    override val name = "blcks.cloud.role_markers"

    override val gathersFacts = false

    override val vars: Map<String, String> =
        mapOf(
            "role_markers_scope" to scope,
            "role_markers" to Json.encodeToString(markers),
            "role_markers_state" to if (absent) "absent" else "present",
        )
}
