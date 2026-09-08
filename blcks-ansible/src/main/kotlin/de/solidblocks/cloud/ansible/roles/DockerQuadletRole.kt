package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * One container the role deploys as a systemd quadlet unit.
 *
 * The privilege options ([user], [capabilities], [readOnly], [tmpfs]) are per container overrides;
 * unset, a container takes the role's defaults, which run it as uid/gid 10000 with every capability
 * dropped and no way to gain one back.
 */
@Serializable
data class DockerQuadletContainer(
    val name: String,
    val image: String,
    val ports: List<String> = emptyList(),
    val environment: Map<String, String> = emptyMap(),
    val volumes: List<String> = emptyList(),
    val command: String? = null,
    /**
     * Account the container runs as, as numeric `uid:gid`. A name is rejected by the role: it would
     * have to exist inside the image. Null takes the role default (10000:10000).
     */
    val user: String? = null,
    /**
     * Capabilities added back after the role drops all of them, by bare name (`NET_BIND_SERVICE`).
     *
     * A binary carrying a file capability does not start at all while that capability is outside
     * the set - it fails to `exec`, rather than failing to bind later.
     */
    val capabilities: List<String> = emptyList(),
    /** Mount the container's own filesystem read only. Paths it still writes go in [tmpfs]. */
    @SerialName("read_only")
    val readOnly: Boolean = false,
    /** Tmpfs mounts, for the paths a [readOnly] container writes. */
    val tmpfs: List<String> = emptyList(),
)

data class DockerQuadletRole(
    val containers: List<DockerQuadletContainer>,
) : TypedRole {
    override val name = "blcks.cloud.docker_quadlet"

    // Role variables are strings, so the container list crosses over as JSON and
    // the role decodes it; a plain playbook passes the same structure as a list.
    override val vars: Map<String, String> =
        mapOf("docker_quadlet_containers" to json.encodeToString(ListSerializer(DockerQuadletContainer.serializer()), containers))

    private companion object {
        // Omit nulls and empty collections so an unset option never reaches the
        // unit template as a literal "None".
        val json = Json { explicitNulls = false }
    }
}
